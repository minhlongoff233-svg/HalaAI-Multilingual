#!/usr/bin/env python3
"""Kiểm tra app/models.py và db/schema.sql mô tả CÙNG MỘT cấu trúc CSDL.

Không cần cài SQLAlchemy hay PostgreSQL: models.py được đọc bằng `ast`, schema.sql được đọc bằng biểu thức chính quy.
So sánh: bảng, cột (kiểu, NULL/NOT NULL, giá trị mặc định phía CSDL), khoá chính, ràng buộc UNIQUE, khoá ngoại
(kể cả ON DELETE) và chỉ mục. Chạy:  python tools/check_schema_sync.py   (mã thoát 1 nếu có lệch).
"""
from __future__ import annotations

import ast
import re
import sys
from dataclasses import dataclass, field
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent

SIMPLE_TYPES = {
    "Text": "text",
    "Integer": "integer",
    "BigInteger": "bigint",
    "Boolean": "boolean",
    "Float": "double precision",
    "Json": "jsonb",
    "BigIntPk": "bigint",
}
# Cột được phép có DEFAULT ở schema.sql dù models.py chỉ đặt giá trị mặc định phía Python.
SCHEMA_ONLY_DEFAULTS = {("chat_sessions", "id")}


@dataclass
class Col:
    sql_type: str
    nullable: bool
    default: str | None = None
    serial: bool = False


@dataclass
class Table:
    name: str
    columns: dict[str, Col] = field(default_factory=dict)
    pk: tuple[str, ...] = ()
    uniques: set[tuple[str, ...]] = field(default_factory=set)
    indexes: dict[str, tuple[str, ...]] = field(default_factory=dict)
    fks: set[tuple[tuple[str, ...], str, tuple[str, ...], str]] = field(default_factory=set)


# ----------------------------------------------------------------------------------------------- models.py
def _call_name(node: ast.AST) -> str | None:
    if isinstance(node, ast.Name):
        return node.id
    if isinstance(node, ast.Attribute):
        return node.attr
    if isinstance(node, ast.Call):
        return _call_name(node.func)
    return None


def _const(node: ast.AST) -> object:
    if isinstance(node, ast.Constant):
        return node.value
    raise ValueError(f"Cần hằng số, nhận {ast.dump(node)[:60]}")


def _kw(call: ast.Call, name: str) -> ast.AST | None:
    for k in call.keywords:
        if k.arg == name:
            return k.value
    return None


def _type_of(node: ast.AST) -> str:
    if isinstance(node, ast.Name) and node.id in SIMPLE_TYPES:
        return SIMPLE_TYPES[node.id]
    if isinstance(node, ast.Call):
        fn = _call_name(node)
        if fn == "String":
            return f"varchar({_const(node.args[0])})"
        if fn in SIMPLE_TYPES:
            return SIMPLE_TYPES[str(fn)]
        if fn == "Uuid":
            return "uuid"
        if fn == "DateTime":
            tz = _kw(node, "timezone")
            return "timestamptz" if tz is not None and _const(tz) is True else "timestamp"
    raise ValueError(f"Kiểu cột chưa được hỗ trợ: {ast.dump(node)[:80]}")


def _server_default(node: ast.AST | None) -> str | None:
    if node is None:
        return None
    if isinstance(node, ast.Constant):
        return "'" + str(node.value) + "'"
    if isinstance(node, ast.Call):
        fn = _call_name(node)
        if fn == "text":
            return str(_const(node.args[0])).lower()
        if fn == "now":
            return "now()"
    raise ValueError(f"server_default chưa được hỗ trợ: {ast.dump(node)[:80]}")


def _is_optional(annotation: ast.AST) -> bool:
    """Mapped[X | None] → True."""
    if isinstance(annotation, ast.Subscript):
        inner = annotation.slice
        if isinstance(inner, ast.BinOp) and isinstance(inner.op, ast.BitOr):
            for side in (inner.left, inner.right):
                if isinstance(side, ast.Constant) and side.value is None:
                    return True
    return False


def _strings(node: ast.AST) -> tuple[str, ...]:
    if isinstance(node, (ast.List, ast.Tuple)):
        return tuple(str(_const(e)) for e in node.elts)
    return (str(_const(node)),)


def _fk_target(spec: str, ondelete: ast.AST | None) -> tuple[str, str, str]:
    table, col = spec.split(".")
    return table, col, (str(_const(ondelete)).upper() if ondelete is not None else "NO ACTION")


def parse_models(source: str) -> dict[str, Table]:
    tables: dict[str, Table] = {}
    for cls in [n for n in ast.parse(source).body if isinstance(n, ast.ClassDef)]:
        tablename = None
        for stmt in cls.body:
            if isinstance(stmt, ast.Assign) and any(isinstance(t, ast.Name) and t.id == "__tablename__" for t in stmt.targets):
                tablename = str(_const(stmt.value))
        if tablename is None:
            continue
        table = Table(tablename)
        pk: list[str] = []
        for stmt in cls.body:
            if isinstance(stmt, ast.AnnAssign) and isinstance(stmt.target, ast.Name) and isinstance(stmt.value, ast.Call):
                name, call = stmt.target.id, stmt.value
                fn = _call_name(call)
                if fn == "_ts":  # cột thời gian: timestamptz NOT NULL DEFAULT now()
                    table.columns[name] = Col("timestamptz", False, "now()")
                    continue
                if fn != "mapped_column":
                    continue
                if not call.args or isinstance(call.args[0], ast.Call) and _call_name(call.args[0]) == "ForeignKey":
                    raise ValueError(f"{tablename}.{name}: cần khai báo kiểu cột tường minh")
                sql_type = _type_of(call.args[0])
                is_pk = _kw(call, "primary_key") is not None and _const(_kw(call, "primary_key")) is True  # type: ignore[arg-type]
                nullable_kw = _kw(call, "nullable")
                nullable = _is_optional(stmt.annotation) if nullable_kw is None else bool(_const(nullable_kw))
                if is_pk:
                    nullable = False
                    pk.append(name)
                auto = _kw(call, "autoincrement")
                serial = is_pk and auto is not None and _const(auto) is True and sql_type == "bigint"
                table.columns[name] = Col(sql_type, nullable, _server_default(_kw(call, "server_default")), serial)
                unique = _kw(call, "unique")
                if unique is not None and _const(unique) is True:
                    table.uniques.add((name,))
                for extra in call.args[1:]:
                    if isinstance(extra, ast.Call) and _call_name(extra) == "ForeignKey":
                        ref_table, ref_col, ondelete = _fk_target(str(_const(extra.args[0])), _kw(extra, "ondelete"))
                        table.fks.add(((name,), ref_table, (ref_col,), ondelete))
            elif isinstance(stmt, ast.Assign) and any(isinstance(t, ast.Name) and t.id == "__table_args__" for t in stmt.targets):
                items = stmt.value.elts if isinstance(stmt.value, (ast.Tuple, ast.List)) else [stmt.value]
                for item in items:
                    if not isinstance(item, ast.Call):
                        continue
                    fn = _call_name(item)
                    if fn == "Index":
                        table.indexes[str(_const(item.args[0]))] = tuple(str(_const(a)) for a in item.args[1:])
                    elif fn == "UniqueConstraint":
                        table.uniques.add(tuple(str(_const(a)) for a in item.args))
                    elif fn == "ForeignKeyConstraint":
                        cols, refs = _strings(item.args[0]), _strings(item.args[1])
                        ref_tables = {r.split(".")[0] for r in refs}
                        if len(ref_tables) != 1:
                            raise ValueError(f"{tablename}: khoá ngoại tham chiếu nhiều bảng")
                        ondelete = _fk_target(refs[0], _kw(item, "ondelete"))[2]
                        table.fks.add((cols, ref_tables.pop(), tuple(r.split(".")[1] for r in refs), ondelete))
        table.pk = tuple(pk)
        tables[tablename] = table
    return tables


# ----------------------------------------------------------------------------------------------- schema.sql
def _split_top(body: str) -> list[str]:
    parts: list[str] = []
    depth = 0
    cur: list[str] = []
    for ch in body:
        if ch == "(":
            depth += 1
        elif ch == ")":
            depth -= 1
        if ch == "," and depth == 0:
            parts.append("".join(cur).strip())
            cur = []
        else:
            cur.append(ch)
    tail = "".join(cur).strip()
    if tail:
        parts.append(tail)
    return parts


def _cols(text: str) -> tuple[str, ...]:
    return tuple(c.strip().lower() for c in text.split(",") if c.strip())


_TYPE_MAP = {"bigserial": "bigint", "timestamptz": "timestamptz", "double precision": "double precision"}
_COL_RE = re.compile(
    r"^(?P<name>[a-z_][a-z0-9_]*)\s+(?P<type>bigserial|varchar\(\d+\)|double precision|timestamptz|bigint|integer|boolean|text|jsonb|uuid)(?=\s|$)(?P<rest>.*)$",
    re.I | re.S,
)
_REF_RE = re.compile(r"REFERENCES\s+(\w+)\s*\(([^)]*)\)(?:\s+ON DELETE\s+(CASCADE|SET NULL|RESTRICT|NO ACTION))?", re.I)
_DEFAULT_RE = re.compile(r"DEFAULT\s+(.+?)(?=\s+(?:NOT NULL|NULL|PRIMARY KEY|UNIQUE|REFERENCES|CHECK)\b|$)", re.I)


def parse_schema(sql: str) -> dict[str, Table]:
    sql = re.sub(r"--[^\n]*", "", sql)
    tables: dict[str, Table] = {}
    for stmt in (s.strip() for s in sql.split(";")):
        if not stmt:
            continue
        m = re.match(r"CREATE TABLE (?:IF NOT EXISTS )?(\w+)\s*\((.*)\)$", stmt, re.I | re.S)
        if m:
            table = Table(m.group(1).lower())
            pk: tuple[str, ...] = ()
            for item in _split_top(m.group(2)):
                flat = re.sub(r"\s+", " ", item)
                cm = re.match(r"CONSTRAINT \w+ (.*)$", flat, re.I)
                body = cm.group(1) if cm else flat
                if re.match(r"PRIMARY KEY\s*\(", body, re.I):
                    pk = _cols(re.search(r"\(([^)]*)\)", body).group(1))  # type: ignore[union-attr]
                elif re.match(r"UNIQUE\s*\(", body, re.I):
                    table.uniques.add(_cols(re.search(r"\(([^)]*)\)", body).group(1)))  # type: ignore[union-attr]
                elif re.match(r"FOREIGN KEY\s*\(", body, re.I):
                    local = _cols(re.search(r"\(([^)]*)\)", body).group(1))  # type: ignore[union-attr]
                    ref = _REF_RE.search(body)
                    assert ref, f"FOREIGN KEY không có REFERENCES: {flat}"
                    table.fks.add((local, ref.group(1).lower(), _cols(ref.group(2)), (ref.group(3) or "NO ACTION").upper()))
                else:
                    col = _COL_RE.match(flat)
                    assert col, f"Không đọc được định nghĩa cột: {flat}"
                    name, raw_type, rest = col.group("name").lower(), col.group("type").lower(), " " + col.group("rest").strip()
                    serial = raw_type == "bigserial"
                    is_pk = bool(re.search(r"\bPRIMARY KEY\b", rest, re.I))
                    nullable = not (re.search(r"\bNOT NULL\b", rest, re.I) or is_pk)
                    dm = _DEFAULT_RE.search(rest)
                    default = dm.group(1).strip().lower() if dm else None
                    table.columns[name] = Col(_TYPE_MAP.get(raw_type, raw_type), nullable, default, serial)
                    if is_pk:
                        pk = (name,)
                    if re.search(r"\bUNIQUE\b", rest, re.I):
                        table.uniques.add((name,))
                    ref = _REF_RE.search(rest)
                    if ref:
                        table.fks.add(((name,), ref.group(1).lower(), _cols(ref.group(2)), (ref.group(3) or "NO ACTION").upper()))
            table.pk = pk
            tables[table.name] = table
            continue
        im = re.match(r"CREATE (?:UNIQUE )?INDEX (?:IF NOT EXISTS )?(\w+) ON (\w+)\s*\(([^)]*)\)$", stmt, re.I | re.S)
        if im:
            tables[im.group(2).lower()].indexes[im.group(1).lower()] = _cols(im.group(3))
            continue
        raise AssertionError(f"Câu lệnh SQL chưa được kiểm tra hỗ trợ: {stmt[:80]!r}")
    return tables


# ----------------------------------------------------------------------------------------------- so sánh
def compare(models: dict[str, Table], schema: dict[str, Table]) -> list[str]:
    problems: list[str] = []
    for tname in sorted(set(models) | set(schema)):
        if tname not in schema:
            problems.append(f"Bảng '{tname}' có trong models.py nhưng thiếu trong schema.sql")
            continue
        if tname not in models:
            problems.append(f"Bảng '{tname}' có trong schema.sql nhưng thiếu trong models.py")
            continue
        m, s = models[tname], schema[tname]
        for cname in sorted(set(m.columns) | set(s.columns)):
            mc, sc = m.columns.get(cname), s.columns.get(cname)
            if mc is None:
                problems.append(f"{tname}.{cname}: chỉ có trong schema.sql")
                continue
            if sc is None:
                problems.append(f"{tname}.{cname}: chỉ có trong models.py")
                continue
            if mc.sql_type != sc.sql_type:
                problems.append(f"{tname}.{cname}: kiểu khác nhau (models {mc.sql_type} ≠ schema {sc.sql_type})")
            if mc.nullable != sc.nullable:
                problems.append(f"{tname}.{cname}: NULL/NOT NULL khác nhau (models nullable={mc.nullable}, schema nullable={sc.nullable})")
            if mc.serial != sc.serial:
                problems.append(f"{tname}.{cname}: tự tăng khác nhau (models {mc.serial}, schema {sc.serial})")
            if not sc.serial:
                if mc.default is not None or (tname, cname) not in SCHEMA_ONLY_DEFAULTS:
                    if mc.default != sc.default:
                        problems.append(f"{tname}.{cname}: DEFAULT khác nhau (models {mc.default!r} ≠ schema {sc.default!r})")
        if m.pk != s.pk:
            problems.append(f"{tname}: khoá chính khác nhau (models {m.pk} ≠ schema {s.pk})")
        if m.uniques != s.uniques:
            problems.append(f"{tname}: UNIQUE khác nhau (models {sorted(m.uniques)} ≠ schema {sorted(s.uniques)})")
        if m.fks != s.fks:
            problems.append(f"{tname}: khoá ngoại khác nhau (models {sorted(m.fks)} ≠ schema {sorted(s.fks)})")
        if m.indexes != s.indexes:
            problems.append(f"{tname}: chỉ mục khác nhau (models {m.indexes} ≠ schema {s.indexes})")
    return problems


def check(root: Path = ROOT) -> list[str]:
    models = parse_models((root / "app" / "models.py").read_text(encoding="utf-8"))
    schema = parse_schema((root / "db" / "schema.sql").read_text(encoding="utf-8"))
    return compare(models, schema)


def main() -> int:
    problems = check()
    if problems:
        print("models.py và schema.sql KHÔNG khớp:")
        for p in problems:
            print("  -", p)
        return 1
    n = len(parse_models((ROOT / "app" / "models.py").read_text(encoding="utf-8")))
    print(f"OK – models.py và schema.sql khớp nhau ({n} bảng).")
    return 0


if __name__ == "__main__":
    sys.exit(main())
