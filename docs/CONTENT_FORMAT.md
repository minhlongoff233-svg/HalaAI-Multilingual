# HALA AI – Định dạng nội dung bài học

Nội dung nằm ở `content/data_*.py` (nguồn, viết gọn bằng helper trong `content/authoring.py`),
`python3 content/build_content.py` kiểm tra + sinh JSON vào:

* `android/app/src/main/assets/content/<lang>.json` (đóng gói trong APK)
* `backend/content/<lang>.json` (máy chủ phát lại qua `/v1/content/*`)

Thêm ngôn ngữ mới = thêm một `data_*.py` có `PACKS = {"<mã>": [lesson(...), ...]}` rồi chạy lại builder; không cần sửa mã ứng dụng.

## 1. Viết nguồn (Python)

```python
from authoring import lesson, V, S, D, G
PACKS = {"zh": [
  lesson(
    id="zh-a0-01", level="A0", order=1, topic="greetings",
    title=("问候", "Chào hỏi"),                 # (tiêu đề tiếng đích, tiêu đề bằng ngôn ngữ giải thích)
    summary="Chào hỏi, tạm biệt và hỏi thăm sức khoẻ.",   # bằng ngôn ngữ giải thích
    vocab=[
      # V(từ, phiên âm, loại từ, nghĩa, (câu ví dụ, phiên âm câu, nghĩa câu), đồng nghĩa=(), trái nghĩa=())
      V("你好", "ni3 hao3", "cụm từ", "xin chào", ("你 好，我 叫 兰。", "ni3 hao3, wo3 jiao4 lan2.", "Xin chào, tôi tên là Lan.")),
      ...                                         # 8 mục (B2–C2: 6–8 mục)
    ],
    sentences=[ S("你 好 吗？", "ni3 hao3 ma5?", "Bạn khỏe không?"), ... ],        # 3–4 câu mẫu
    dialogue=[ D("A", "你 好！", "ni3 hao3!", "Xin chào!"), D("B", ...), ... ],     # 6 lượt, 2 người nói A/B
    grammar=[ G("Câu hỏi với 吗", "Thêm 吗 vào cuối câu trần thuật để tạo câu hỏi có/không.",
                [("你 是 学生 吗？", "ni3 shi4 xue2 sheng5 ma5?", "Bạn là học sinh à?")]) ],  # 1–2 ghi chú
  ),
]}
```

`gloss_lang="vi"` là mặc định (nghĩa/ghi chú bằng tiếng Việt). Gói tiếng Việt làm ngôn ngữ đích dùng `gloss_lang="en"`.

### Quy ước theo ngôn ngữ

| Ngôn ngữ | Cách viết `text` | Cách viết `reading` (phiên âm) |
|---|---|---|
| zh | **Tách từ bằng dấu cách** (`你 好，我 叫 兰。`); builder bỏ dấu cách khi hiển thị và dùng làm `tokens` | **Pinyin số**, mỗi **âm tiết một token**: `ni3 hao3`; thanh nhẹ `5` (hoặc không số); `ü` viết `v`;儿化 viết riêng `r5`. Builder đổi thành dấu thanh (`nǐ hǎo`) và sinh `tones` |
| ja | Tách từ bằng dấu cách (`わたし は 学生 です。`); trợ từ は/へ/を **phải là token riêng** | **Hiragana** (katakana tự đổi thành hiragana; trường âm `ー` giữ nguyên), cũng tách từ bằng dấu cách và **cùng số token** với `text`. Builder sinh romaji (Hepburn) và katakana |
| ko | Câu tự nhiên có dấu cách | Romaja theo **phát âm** (Revised Romanization, chữ thường, không dấu gạch ngang), vd `annyeonghaseyo`, `gamsahamnida` |
| en | Câu tự nhiên | IPA Mỹ trong `/…/` cho **từ vựng**; câu/hội thoại có thể để `""` |
| fr de es it pt id | Câu tự nhiên | IPA trong `/…/` cho từ vựng; câu để `""` |
| ru th ar hi | Câu tự nhiên (th: tách từ bằng dấu cách như zh) | Phiên âm La-tinh đọc được (ru: `privet`, th: `sawatdii khrap`, ar: `marhaban`, hi: `namaste`) cho **cả từ vựng lẫn câu** |
| vi (đích) | Câu tự nhiên có dấu | `""` |

* `pos`: loại từ bằng tiếng Việt ngắn gọn (`danh từ`, `động từ`, `tính từ`, `trạng từ`, `cụm từ`, `thán từ`, `số từ`, `đại từ`, `giới từ`, `liên từ`, `lượng từ`, `trợ từ`…).
* `syn`/`ant`: danh sách từ đồng/trái nghĩa **bằng ngôn ngữ đích** (tiếng Anh: nên có khi tự nhiên; ngôn ngữ khác có thể rỗng).
* Mọi câu ví dụ phải **chứa** từ vựng của mục đó (dạng chia/biến thể chấp nhận được).
* Tên nhân vật nhất quán theo ngôn ngữ (Lan, Minh, Anna, Tom, 小明, 田中…).

## 2. Chương trình mẫu (mỗi ngôn ngữ chính 12 bài, id `{lang}-{level}-{nn}`)

| order | id | chủ đề (`topic`) |
|---|---|---|
| 1 | a0-01 | `greetings` chào hỏi |
| 2 | a0-02 | `introduce` giới thiệu bản thân (tên, quốc tịch, nghề) |
| 3 | a0-03 | `numbers` số 1–10, tuổi, “bao nhiêu” |
| 4 | a1-01 | `family` gia đình |
| 5 | a1-02 | `food_drink` đồ ăn thức uống, gọi món |
| 6 | a1-03 | `shopping` mua sắm, giá tiền |
| 7 | a2-01 | `daily_routine` sinh hoạt hằng ngày, giờ giấc |
| 8 | a2-02 | `directions` hỏi đường, phương tiện |
| 9 | b1-01 | `travel` du lịch, khách sạn, sân bay |
| 10 | b2-01 | `opinions` bày tỏ quan điểm, đồng ý/phản đối |
| 11 | c1-01 | `technology_society` công nghệ và xã hội |
| 12 | c2-01 | `idioms_nuance` thành ngữ, sắc thái diễn đạt |

Gói khởi đầu (các ngôn ngữ còn lại): 3 bài `{lang}-a0-01` greetings (10 từ), `{lang}-a0-02` numbers 1–10 (10 từ), `{lang}-a1-01` food_drink (8 từ).

## 3. JSON đầu ra (`schema` = 1) — ứng dụng Android và backend đọc đúng định dạng này

```json
{
  "schema": 1, "lang": "zh", "version": 1,
  "lessons": [{
    "id": "zh-a0-01", "lang": "zh", "level": "A0", "order": 1, "topic": "greetings",
    "title": {"target": "问候", "tr": {"vi": "Chào hỏi"}},
    "summary": {"vi": "Chào hỏi, tạm biệt…"},
    "vocab": [{
      "id": "zh-a0-01-v01", "word": "你好", "reading": "nǐ hǎo", "roman": "ni3 hao3",
      "katakana": "", "tones": "3-3", "pos": "cụm từ", "meaning": {"vi": "xin chào"},
      "example": {"text": "你好，我叫兰。", "reading": "nǐ hǎo, wǒ jiào lán.", "roman": "", "tokens": ["你好，", "我", "叫", "兰。"], "tr": {"vi": "Xin chào, tôi tên là Lan."}},
      "synonyms": [], "antonyms": []
    }],
    "sentences": [{"text": "", "reading": "", "roman": "", "tokens": [], "tr": {"vi": ""}}],
    "dialogue":  [{"speaker": "A", "text": "", "reading": "", "roman": "", "tokens": [], "tr": {"vi": ""}}],
    "grammar":   [{"title": {"vi": ""}, "body": {"vi": ""}, "examples": [{"text": "", "reading": "", "roman": "", "tokens": [], "tr": {"vi": ""}}]}],
    "video": {"url": null, "cues": []}
  }]
}
```

* `roman`: zh = pinyin số; ja = romaji; còn lại `""`. `katakana`: chỉ ja. `tones`: chỉ zh, ví dụ `"3-3"`.
* `tr` / `meaning` là bản đồ `{mã_ngôn_ngữ_giải_thích: chuỗi}`; ứng dụng chọn ngôn ngữ giải thích của khoá học, rồi `vi`, rồi `en`.
* `video.cues` (tuỳ chọn): `[{"start_ms":0,"end_ms":2500,"text":"…","tr":{"vi":"…"}}]` đồng bộ phụ đề khi `video.url` có giá trị (Media3).
* Bài học do AI sinh (`/v1/lessons/generate`) dùng **đúng** cấu trúc này (id `ai-…`).
