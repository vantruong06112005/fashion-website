import os
import re
from docx import Document

docx_path = "docs/backend/BACKEND.docx"
doc = Document(docx_path)

print(f"Total paragraphs: {len(doc.paragraphs)}")
print(f"Total tables: {len(doc.tables)}")

headings = []
raw_markdown_issues = []

for p_idx, p in enumerate(doc.paragraphs):
    text = p.text
    # check headings
    if re.match(r'^(4\.1(\.\d+)*)\.?\s+', text):
        headings.append(text)
    
    # check raw markdown artifacts
    if re.search(r'\*\*[^*]+\*\*', text) or re.search(r'`[^`]+`', text) or "```" in text or "##" in text:
        raw_markdown_issues.append((f"p[{p_idx}]", text[:80]))

for t_idx, table in enumerate(doc.tables):
    for r_idx, row in enumerate(table.rows):
        for c_idx, cell in enumerate(row.cells):
            c_text = cell.text
            if re.search(r'\*\*[^*]+\*\*', c_text) or re.search(r'`[^`]+`', c_text) or "|---" in c_text:
                raw_markdown_issues.append((f"tbl[{t_idx}][{r_idx}][{c_idx}]", c_text[:80]))

print("\n--- Headings check (sample 15): ---")
for h in headings[:15]:
    print("  ", h)

print(f"\nTotal Headings matched: {len(headings)}")

print(f"\n--- Raw Markdown issues found: {len(raw_markdown_issues)} ---")
for issue in raw_markdown_issues[:10]:
    print("  ", issue[0], "->", issue[1])

# Image check in document
image_parts = [p for p in doc.part.related_parts.values() if "image" in p.content_type]
print(f"\nEmbedded images count in docx: {len(image_parts)}")
for idx, img in enumerate(image_parts):
    print(f"  Image {idx+1}: {img.partname} ({len(img.blob)} bytes)")

file_size_kb = os.path.getsize(docx_path) / 1024
print(f"\nFinal BACKEND.docx file size: {file_size_kb:.2f} KB")
