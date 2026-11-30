import os
import re
from docx import Document
from docx.shared import Cm, Pt, RGBColor
from docx.enum.text import WD_ALIGN_PARAGRAPH
from docx.enum.table import WD_TABLE_ALIGNMENT
from docx.oxml import parse_xml
from docx.oxml.ns import nsdecls

def set_cell_background(cell, fill_hex):
    tcPr = cell._tc.get_or_add_tcPr()
    tcPr.append(parse_xml(f'<w:shd {nsdecls("w")} w:fill="{fill_hex}"/>'))

def set_cell_margins(cell, top=100, bottom=100, left=150, right=150):
    tcPr = cell._tc.get_or_add_tcPr()
    tcMar = parse_xml(
        f'<w:tcMar {nsdecls("w")}>'
        f'<w:top w:w="{top}" w:type="dxa"/>'
        f'<w:bottom w:w="{bottom}" w:type="dxa"/>'
        f'<w:left w:w="{left}" w:type="dxa"/>'
        f'<w:right w:w="{right}" w:type="dxa"/>'
        f'</w:tcMar>'
    )
    tcPr.append(tcMar)

def set_table_borders(table, color="D3D3D3"):
    tblPr = table._tbl.tblPr
    borders = parse_xml(
        f'<w:tblBorders {nsdecls("w")}>'
        f'<w:top w:val="single" w:sz="4" w:space="0" w:color="{color}"/>'
        f'<w:bottom w:val="single" w:sz="6" w:space="0" w:color="{color}"/>'
        f'<w:insideH w:val="single" w:sz="4" w:space="0" w:color="{color}"/>'
        f'<w:insideV w:val="none"/>'
        f'<w:left w:val="none"/>'
        f'<w:right w:val="none"/>'
        f'</w:tblBorders>'
    )
    tblPr.append(borders)

def add_formatted_text(p, text, base_font="Times New Roman", base_size=13, is_italic=False, is_bold=False):
    # Step 1: Extract all code spans `...` into a lookup table and replace with placeholders
    code_map = {}
    code_counter = [0]

    def repl_code(m):
        idx = code_counter[0]
        code_counter[0] += 1
        placeholder = f"\x00CODE_{idx}\x00"
        code_map[placeholder] = m.group(1)
        return placeholder

    text_no_code = re.sub(r'`([^`]+)`', repl_code, text)

    # Step 2: Parse bold (**...**) on text_no_code
    bold_tokens = re.split(r'(\*\*[^*]+\*\*)', text_no_code)

    for b_tok in bold_tokens:
        if not b_tok:
            continue
        cur_bold = is_bold
        content = b_tok
        if b_tok.startswith("**") and b_tok.endswith("**"):
            cur_bold = True
            content = b_tok[2:-2]

        # Step 3: Parse italic (*...*) on content
        it_tokens = re.split(r'(\*[^*]+\*)', content)
        for it_tok in it_tokens:
            if not it_tok:
                continue
            cur_italic = is_italic
            sub_content = it_tok
            if it_tok.startswith("*") and it_tok.endswith("*") and len(it_tok) > 2:
                cur_italic = True
                sub_content = it_tok[1:-1]

            # Step 4: Expand code placeholders
            final_tokens = re.split(r'(\x00CODE_\d+\x00)', sub_content)
            for f_tok in final_tokens:
                if not f_tok:
                    continue
                if f_tok in code_map:
                    run = p.add_run(code_map[f_tok])
                    run.font.name = "Consolas"
                    run.font.size = Pt(11)
                    run.bold = cur_bold
                    run.italic = cur_italic
                    run.font.color.rgb = RGBColor(0, 0, 0)
                else:
                    run = p.add_run(f_tok)
                    run.font.name = base_font
                    run.font.size = Pt(base_size)
                    run.bold = cur_bold
                    run.italic = cur_italic
                    run.font.color.rgb = RGBColor(0, 0, 0)

def build_docx(md_path, docx_path):
    with open(md_path, "r", encoding="utf-8") as f:
        md_text = f.read()

    doc = Document()

    # 1. Page Setup A4 & Margins (Trái 3cm, Phải 2cm, Trên 2cm, Dưới 2cm)
    for section in doc.sections:
        section.page_width = Cm(21.0)
        section.page_height = Cm(29.7)
        section.left_margin = Cm(3.0)
        section.right_margin = Cm(2.0)
        section.top_margin = Cm(2.0)
        section.bottom_margin = Cm(2.0)

    # 2. Base Normal Style
    normal_style = doc.styles['Normal']
    normal_style.font.name = 'Times New Roman'
    normal_style.font.size = Pt(13)
    normal_style.font.color.rgb = RGBColor(0, 0, 0)
    normal_style.paragraph_format.line_spacing = 1.5
    normal_style.paragraph_format.alignment = WD_ALIGN_PARAGRAPH.JUSTIFY
    normal_style.paragraph_format.space_after = Pt(4)

    lines = md_text.split("\n")
    i = 0
    in_code_block = False
    code_block_lines = []

    while i < len(lines):
        line = lines[i]
        stripped = line.strip()

        # Handle Code block (```text or ```)
        if stripped.startswith("```"):
            if not in_code_block:
                in_code_block = True
                code_block_lines = []
            else:
                in_code_block = False
                full_code = "\n".join(code_block_lines)
                p_code = doc.add_paragraph()
                p_code.alignment = WD_ALIGN_PARAGRAPH.LEFT
                p_code.paragraph_format.first_line_indent = Cm(0)
                p_code.paragraph_format.line_spacing = 1.0
                p_code.paragraph_format.space_before = Pt(4)
                p_code.paragraph_format.space_after = Pt(6)
                
                # set background shading on paragraph
                pPr = p_code._p.get_or_add_pPr()
                pPr.append(parse_xml(f'<w:shd {nsdecls("w")} w:fill="F4F4F4"/>'))
                
                run = p_code.add_run(full_code)
                run.font.name = "Consolas"
                run.font.size = Pt(10)
                run.font.color.rgb = RGBColor(0, 0, 0)
            i += 1
            continue

        if in_code_block:
            code_block_lines.append(line)
            i += 1
            continue

        # Blank line
        if not stripped:
            i += 1
            continue

        # Heading 1: # 4.1. Backend
        if stripped.startswith("# "):
            title = stripped[2:].strip()
            h1 = doc.add_paragraph()
            h1.alignment = WD_ALIGN_PARAGRAPH.LEFT
            h1.paragraph_format.first_line_indent = Cm(0)
            h1.paragraph_format.space_before = Pt(14)
            h1.paragraph_format.space_after = Pt(6)
            h1.paragraph_format.keep_with_next = True
            add_formatted_text(h1, title, base_size=16, is_bold=True)
            i += 1
            continue

        # Heading 2: ## 4.1.x
        if stripped.startswith("## "):
            title = stripped[3:].strip()
            h2 = doc.add_paragraph()
            h2.alignment = WD_ALIGN_PARAGRAPH.LEFT
            h2.paragraph_format.first_line_indent = Cm(0)
            h2.paragraph_format.space_before = Pt(12)
            h2.paragraph_format.space_after = Pt(4)
            h2.paragraph_format.keep_with_next = True
            add_formatted_text(h2, title, base_size=14, is_bold=True)
            i += 1
            continue

        # Heading 3: ### 4.1.6.x hoặc ### 1.
        if stripped.startswith("### "):
            title = stripped[4:].strip()
            h3 = doc.add_paragraph()
            h3.alignment = WD_ALIGN_PARAGRAPH.LEFT
            h3.paragraph_format.first_line_indent = Cm(0)
            h3.paragraph_format.space_before = Pt(8)
            h3.paragraph_format.space_after = Pt(3)
            h3.paragraph_format.keep_with_next = True
            add_formatted_text(h3, title, base_size=13, is_bold=True)
            i += 1
            continue

        # Table Caption: *Bảng 4.x: ...*
        if stripped.startswith("*Bảng 4.") and stripped.endswith("*"):
            caption_text = stripped[1:-1].strip()
            p_cap = doc.add_paragraph()
            p_cap.alignment = WD_ALIGN_PARAGRAPH.CENTER
            p_cap.paragraph_format.first_line_indent = Cm(0)
            p_cap.paragraph_format.space_before = Pt(8)
            p_cap.paragraph_format.space_after = Pt(2)
            p_cap.paragraph_format.keep_with_next = True
            add_formatted_text(p_cap, caption_text, base_size=12, is_italic=True)
            i += 1
            continue

        # Figure Caption: *Hình 4.x: ...*
        if stripped.startswith("*Hình 4.") and stripped.endswith("*"):
            caption_text = stripped[1:-1].strip()
            p_cap = doc.add_paragraph()
            p_cap.alignment = WD_ALIGN_PARAGRAPH.CENTER
            p_cap.paragraph_format.first_line_indent = Cm(0)
            p_cap.paragraph_format.space_before = Pt(2)
            p_cap.paragraph_format.space_after = Pt(8)
            add_formatted_text(p_cap, caption_text, base_size=12, is_italic=True)
            i += 1
            continue

        # Image link: ![alt](path)
        m_img = re.match(r'!\[([^\]]*)\]\(([^)]+)\)', stripped)
        if m_img:
            img_rel = m_img.group(2)
            img_full = os.path.normpath(os.path.join(os.path.dirname(md_path), img_rel))
            if os.path.exists(img_full):
                p_img = doc.add_paragraph()
                p_img.alignment = WD_ALIGN_PARAGRAPH.CENTER
                p_img.paragraph_format.first_line_indent = Cm(0)
                p_img.paragraph_format.space_before = Pt(6)
                p_img.paragraph_format.space_after = Pt(2)
                p_img.paragraph_format.keep_with_next = True
                run = p_img.add_run()
                run.add_picture(img_full, width=Cm(15.0))
            i += 1
            continue

        # Table block: starts with | and contains |
        if stripped.startswith("|") and stripped.endswith("|"):
            table_lines = []
            while i < len(lines) and lines[i].strip().startswith("|") and lines[i].strip().endswith("|"):
                table_lines.append(lines[i].strip())
                i += 1

            if len(table_lines) >= 2:
                header_row = [c.strip() for c in table_lines[0].split("|")[1:-1]]
                data_rows = []
                for t_line in table_lines[2:]:
                    cells = [c.strip() for c in t_line.split("|")[1:-1]]
                    data_rows.append(cells)

                cols_count = len(header_row)
                tbl = doc.add_table(rows=len(data_rows) + 1, cols=cols_count)
                tbl.alignment = WD_TABLE_ALIGNMENT.CENTER
                set_table_borders(tbl, "D0D0D0")

                # Header
                hdr_cells = tbl.rows[0].cells
                for col_idx, h_text in enumerate(header_row):
                    hdr_cells[col_idx].text = ""
                    p_hdr = hdr_cells[col_idx].paragraphs[0]
                    p_hdr.alignment = WD_ALIGN_PARAGRAPH.LEFT
                    p_hdr.paragraph_format.first_line_indent = Cm(0)
                    p_hdr.paragraph_format.line_spacing = 1.0
                    p_hdr.paragraph_format.space_before = Pt(2)
                    p_hdr.paragraph_format.space_after = Pt(2)
                    add_formatted_text(p_hdr, h_text, base_size=12, is_bold=True)
                    set_cell_background(hdr_cells[col_idx], "EAEAEA")
                    set_cell_margins(hdr_cells[col_idx], top=120, bottom=120, left=150, right=150)

                trPr = tbl.rows[0]._tr.get_or_add_trPr()
                trPr.append(parse_xml(f'<w:tblHeader {nsdecls("w")}/>'))
                trPr.append(parse_xml(f'<w:cantSplit {nsdecls("w")}/>'))

                # Body Rows
                for r_idx, row_data in enumerate(data_rows):
                    row_cells = tbl.rows[r_idx + 1].cells
                    r_trPr = tbl.rows[r_idx + 1]._tr.get_or_add_trPr()
                    r_trPr.append(parse_xml(f'<w:cantSplit {nsdecls("w")}/>'))

                    bg_color = "FAFAFA" if r_idx % 2 == 1 else "FFFFFF"

                    for col_idx in range(cols_count):
                        val = row_data[col_idx] if col_idx < len(row_data) else ""
                        row_cells[col_idx].text = ""
                        p_cell = row_cells[col_idx].paragraphs[0]
                        p_cell.alignment = WD_ALIGN_PARAGRAPH.LEFT
                        p_cell.paragraph_format.first_line_indent = Cm(0)
                        p_cell.paragraph_format.line_spacing = 1.0
                        p_cell.paragraph_format.space_before = Pt(2)
                        p_cell.paragraph_format.space_after = Pt(2)
                        add_formatted_text(p_cell, val, base_size=12, is_bold=False)
                        set_cell_background(row_cells[col_idx], bg_color)
                        set_cell_margins(row_cells[col_idx], top=100, bottom=100, left=150, right=150)

                total_w_cm = 16.0
                if cols_count == 2:
                    col_widths = [Cm(4.5), Cm(11.5)]
                elif cols_count == 3:
                    col_widths = [Cm(3.8), Cm(4.2), Cm(8.0)]
                elif cols_count == 4:
                    col_widths = [Cm(2.2), Cm(4.5), Cm(3.3), Cm(6.0)]
                elif cols_count == 5:
                    col_widths = [Cm(2.0), Cm(3.5), Cm(2.5), Cm(3.0), Cm(5.0)]
                else:
                    col_widths = [Cm(total_w_cm / cols_count)] * cols_count

                for row in tbl.rows:
                    for c_idx, cell in enumerate(row.cells):
                        cell.width = col_widths[c_idx]

                p_after = doc.add_paragraph()
                p_after.paragraph_format.space_before = Pt(0)
                p_after.paragraph_format.space_after = Pt(4)
                p_after.paragraph_format.line_spacing = 1.0
                p_after.paragraph_format.first_line_indent = Cm(0)
            continue

        # Bullet list (- ...)
        if stripped.startswith("- ") or stripped.startswith("* "):
            bullet_text = stripped[2:].strip()
            p_bullet = doc.add_paragraph()
            p_bullet.paragraph_format.first_line_indent = Cm(0.5)
            p_bullet.paragraph_format.left_indent = Cm(0.5)
            p_bullet.paragraph_format.space_before = Pt(1)
            p_bullet.paragraph_format.space_after = Pt(2)
            p_bullet.paragraph_format.line_spacing = 1.5
            p_bullet.alignment = WD_ALIGN_PARAGRAPH.JUSTIFY

            run_b = p_bullet.add_run("• ")
            run_b.font.name = "Times New Roman"
            run_b.font.size = Pt(13)
            run_b.bold = True
            add_formatted_text(p_bullet, bullet_text, base_size=13)
            i += 1
            continue

        # Numbered list (1. ...)
        m_num = re.match(r'^(\d+)\.\s+(.*)$', stripped)
        if m_num:
            num_idx = m_num.group(1)
            num_text = m_num.group(2)
            p_num = doc.add_paragraph()
            p_num.paragraph_format.first_line_indent = Cm(0.5)
            p_num.paragraph_format.left_indent = Cm(0.5)
            p_num.paragraph_format.space_before = Pt(2)
            p_num.paragraph_format.space_after = Pt(2)
            p_num.paragraph_format.line_spacing = 1.5
            p_num.alignment = WD_ALIGN_PARAGRAPH.JUSTIFY

            run_n = p_num.add_run(f"{num_idx}. ")
            run_n.font.name = "Times New Roman"
            run_n.font.size = Pt(13)
            run_n.bold = True
            add_formatted_text(p_num, num_text, base_size=13)
            i += 1
            continue

        # Normal Paragraph
        p_norm = doc.add_paragraph()
        p_norm.paragraph_format.first_line_indent = Cm(1.0)
        p_norm.paragraph_format.space_before = Pt(2)
        p_norm.paragraph_format.space_after = Pt(4)
        p_norm.paragraph_format.line_spacing = 1.5
        p_norm.alignment = WD_ALIGN_PARAGRAPH.JUSTIFY
        add_formatted_text(p_norm, stripped, base_size=13)
        i += 1

    doc.save(docx_path)
    print(f"Successfully generated Word document at {docx_path}!")

if __name__ == "__main__":
    build_docx("docs/backend/BACKEND.md", "docs/backend/BACKEND.docx")
