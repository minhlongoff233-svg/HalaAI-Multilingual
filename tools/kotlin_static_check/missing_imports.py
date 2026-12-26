#!/usr/bin/env python3
"""Tìm import THIẾU thật sự trong mã Kotlin, dựa trên log của run.sh.

Ý tưởng: trình biên dịch (không có Android SDK) báo "unresolved reference 'X'" cho cả
  (a) tên có import nhưng thư viện không có mặt  -> nhiễu, bỏ qua;
  (b) tên KHÔNG có import trong tệp và cũng không khai báo trong dự án -> khả năng cao là thiếu import (lỗi thật).
Script chỉ in nhóm (b).

Dùng:  python3 missing_imports.py [đường/dẫn/full.log]
       (mặc định: $WORK/full.log hoặc ./work/full.log cạnh script)
"""
import os
import re
import sys
from collections import defaultdict

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.abspath(os.path.join(HERE, "..", ".."))
LOG = sys.argv[1] if len(sys.argv) > 1 else os.path.join(os.environ.get("WORK", os.path.join(HERE, "work")), "full.log")
SRC_ROOT = os.path.join(ROOT, "android", "app", "src", "main", "java")

# Thành viên của scope Compose (không cần import khi gọi trong lambda có receiver).
SCOPE_MEMBERS = {
    "weight", "align", "alignBy", "fillParentMaxWidth", "fillParentMaxHeight", "fillParentMaxSize",
    "animateItem", "animateContentSize", "matchParentSize", "alignByBaseline", "it", "this",
    "ColumnScope", "RowScope", "BoxScope", "LazyItemScope", "LazyListScope",
    "AnimatedVisibilityScope", "DrawScope", "drawContext", "center", "size",
}

# Hàm mở rộng (thường gọi sau dấu chấm trên Modifier/Color/State...) mà Compose yêu cầu import tường minh.
COMPOSE_EXT = {
    "clickable", "combinedClickable", "clip", "background", "border", "padding", "size", "fillMaxSize",
    "fillMaxWidth", "fillMaxHeight", "height", "width", "offset", "rotate", "scale", "alpha", "shadow",
    "graphicsLayer", "drawBehind", "drawWithContent", "pointerInput", "semantics", "testTag", "verticalScroll",
    "horizontalScroll", "imePadding", "navigationBarsPadding", "statusBarsPadding", "systemBarsPadding",
    "wrapContentSize", "wrapContentWidth", "wrapContentHeight", "aspectRatio", "blur", "zIndex", "toggleable",
    "selectable", "focusable", "onGloballyPositioned", "heightIn", "widthIn", "sizeIn", "defaultMinSize",
    "requiredSize", "safeDrawingPadding", "windowInsetsPadding", "consumeWindowInsets", "copy", "getValue",
    "setValue", "provideDelegate", "collectAsState", "collectAsStateWithLifecycle", "toArgb", "toColorInt",
    "toPx", "toDp", "toSp", "dp", "sp", "em", "onFocusChanged", "focusRequester", "onKeyEvent", "pointerHoverIcon",
    "nestedScroll", "scrollable", "draggable", "swipeable", "tween", "spring", "keyframes", "infiniteRepeatable",
    "animateColorAsState", "animateFloatAsState", "animateDpAsState", "lerp", "toRoute",
}

toplevel_re = re.compile(
    r"^((?:(?:public|private|internal|protected|data|sealed|enum|abstract|open|inline|suspend|operator|infix|"
    r"tailrec|annotation|const|lateinit|value|external|actual|expect)\s+)*)"
    r"(?:fun|val|var|class|object|interface|typealias)\s+(?:<[^>]*>\s*)?(?:[\w<>?,. ]+?\.)?`?(\w+)`?"
)
pkg_re = re.compile(r"^package\s+([\w.]+)", re.M)

decl_re = re.compile(r"\b(?:fun|val|var|class|object|interface|typealias)\s+(?:<[^>]*>\s*)?(?:[A-Za-z0-9_.]+\.)?`?([A-Za-z_][A-Za-z0-9_]*)`?")
enum_entry_re = re.compile(r"^\s{4,}([A-Z][A-Z0-9_]+)\s*[,(;{]?\s*$")
import_re = re.compile(r"^import\s+([\w.]+)(?:\.\*)?(?:\s+as\s+(\w+))?\s*$", re.M)
err_re = re.compile(r"^(\S+\.kt):(\d+):(\d+): error: unresolved reference '([^']+)'")


def main() -> int:
    if not os.path.exists(LOG):
        print("không thấy log:", LOG)
        return 2

    declared = set()
    files = {}
    for dp, _, fns in os.walk(SRC_ROOT):
        for fn in fns:
            if fn.endswith(".kt"):
                p = os.path.join(dp, fn)
                txt = open(p, encoding="utf-8").read()
                files[os.path.relpath(p, ROOT)] = txt
                declared.update(decl_re.findall(txt))
                for line in txt.splitlines():
                    m = enum_entry_re.match(line)
                    if m:
                        declared.add(m.group(1))
                # tham số/hàm tạo data class: tên thuộc tính xuất hiện dạng `val x:` đã bắt ở trên

    pkg_of = {}
    toplevel = defaultdict(list)  # tên -> [(package, private)]
    for rel, txt in files.items():
        m = pkg_re.search(txt)
        pkg = m.group(1) if m else ""
        pkg_of[rel] = pkg
        for line in txt.splitlines():
            if not line or line[0] in " \t/*@}":
                continue
            mm = toplevel_re.match(line)
            if mm:
                toplevel[mm.group(2)].append((pkg, "private" in mm.group(1).split()))

    imports = {}
    wildcard = {}
    for rel, txt in files.items():
        names = set()
        wild = []
        for line in txt.splitlines():
            line = line.strip()
            if not line.startswith("import "):
                continue
            body = line[len("import "):].strip()
            alias = None
            if " as " in body:
                body, alias = [s.strip() for s in body.split(" as ", 1)]
            if body.endswith(".*"):
                wild.append(body[:-2])
            else:
                names.add(alias or body.rsplit(".", 1)[-1])
        imports[rel] = names
        wildcard[rel] = wild

    lines_of = {rel: txt.splitlines() for rel, txt in files.items()}
    hits = defaultdict(lambda: defaultdict(list))
    proj_hits = defaultdict(lambda: defaultdict(list))
    for line in open(LOG, encoding="utf-8", errors="replace"):
        m = err_re.match(line)
        if not m:
            continue
        rel, ln, col, name = m.group(1), int(m.group(2)), int(m.group(3)), m.group(4)
        if rel not in files:
            continue
        if name in toplevel and name not in imports[rel]:
            pubs = {pk for pk, priv in toplevel[name] if not priv}
            if pubs and pkg_of[rel] not in pubs:
                proj_hits[rel][name].append(ln)
            continue
        if name in imports[rel] or name in declared or name in SCOPE_MEMBERS:
            continue
        src = lines_of[rel][ln - 1] if 0 < ln <= len(lines_of[rel]) else ""
        if src.lstrip().startswith("import ") or src.lstrip().startswith("package "):
            continue  # phần đường dẫn của dòng import: nhiễu
        after_dot = col >= 2 and col - 2 < len(src) and src[col - 2] == "."
        # Tên sau dấu chấm là thành viên của kiểu nhận (thường là kiểu thư viện chưa có) -> nhiễu,
        # trừ các hàm mở rộng của Compose vốn BẮT BUỘC import.
        if after_dot and name not in COMPOSE_EXT:
            continue
        hits[rel][name].append(ln)

    print("== Tên top-level CỦA DỰ ÁN dùng ở package khác mà không import (lỗi thật nếu có) ==")
    ptotal = 0
    for rel in sorted(proj_hits):
        for name, lns in sorted(proj_hits[rel].items()):
            ptotal += 1
            where = ", ".join(sorted({pk for pk, _ in toplevel[name]}))
            print(f"{rel}: '{name}' dòng {sorted(set(lns))[:6]} (khai báo ở: {where})")
    print(f"Tổng: {ptotal}\n")
    print("== Tên thư viện nghi thiếu import ==")
    total = 0
    for rel in sorted(hits):
        for name, lns in sorted(hits[rel].items()):
            total += 1
            wild = wildcard[rel]
            note = f"  (có import wildcard: {', '.join(wild)})" if wild else ""
            print(f"{rel}: '{name}' dòng {sorted(set(lns))[:6]}{note}")
    print(f"\nTổng nhóm nghi thiếu import: {total}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
