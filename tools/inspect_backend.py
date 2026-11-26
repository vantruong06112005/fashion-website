import os
import re
import json

ROOT = r"e:\LapTrinhWWW_BTL\fashion-website\src\main\java\iuh\fit\fashionwebsite"

def analyze_controllers():
    ctrl_dir = os.path.join(ROOT, "controller")
    result = []
    
    # regex for request mappings
    mapping_re = re.compile(
        r'(@(GetMapping|PostMapping|PutMapping|DeleteMapping|PatchMapping|MessageMapping)\s*(?:\(([^)]*)\))?)'
        r'([\s\S]*?)'
        r'((?:public\s+|protected\s+|private\s+)?[\w<>,\[\]\s]+\s+(\w+)\s*\(([^)]*)\))'
    )
    
    for dirpath, _, filenames in os.walk(ctrl_dir):
        for f in filenames:
            if not f.endswith(".java"):
                continue
            path = os.path.join(dirpath, f)
            with open(path, "r", encoding="utf-8") as fp:
                content = fp.read()
            
            # RequestMapping on class
            base_url = ""
            m_base = re.search(r'@RequestMapping\((?:value\s*=\s*)?["\']([^"\']+)["\']\)', content)
            if m_base:
                base_url = m_base.group(1).strip()
            
            # PreAuthorize on class
            class_preauth = ""
            m_cpre = re.search(r'@PreAuthorize\(["\']([^"\']+)["\']\)\s*(?:@\w+\s*)*(?:public\s+)?class', content)
            if m_cpre:
                class_preauth = m_cpre.group(1).strip()
            
            methods = []
            # Scan method by method
            # We can split content by lines and find annotations
            lines = content.split("\n")
            i = 0
            while i < len(lines):
                line = lines[i].strip()
                if any(line.startswith(m) for m in ["@GetMapping", "@PostMapping", "@PutMapping", "@DeleteMapping", "@PatchMapping", "@MessageMapping"]):
                    ann_text = line
                    # collect multiline annotation
                    while "(" in ann_text and ")" not in ann_text and i + 1 < len(lines):
                        i += 1
                        ann_text += " " + lines[i].strip()
                    
                    # check for preauthorize right above or below
                    preauth = class_preauth
                    # check previous lines
                    for prev_idx in range(max(0, i - 4), i):
                        if "@PreAuthorize" in lines[prev_idx]:
                            m_p = re.search(r'@PreAuthorize\(["\']([^"\']+)["\']\)', lines[prev_idx])
                            if m_p:
                                preauth = m_p.group(1).strip()
                    
                    # check following lines until method signature
                    j = i + 1
                    method_sig = ""
                    while j < len(lines) and j < i + 8:
                        nxt = lines[j].strip()
                        if "@PreAuthorize" in nxt:
                            m_p = re.search(r'@PreAuthorize\(["\']([^"\']+)["\']\)', nxt)
                            if m_p:
                                preauth = m_p.group(1).strip()
                        elif nxt.startswith("@"):
                            pass
                        elif "(" in nxt and not nxt.startswith("//") and not nxt.startswith("/*"):
                            method_sig = nxt
                            break
                        j += 1
                    
                    # parse verb and path
                    m_verb = re.match(r'@(GetMapping|PostMapping|PutMapping|DeleteMapping|PatchMapping|MessageMapping)(?:\((.*)\))?', ann_text)
                    if m_verb:
                        verb = m_verb.group(1).replace("Mapping", "").upper()
                        args = m_verb.group(2) or ""
                        sub_path = ""
                        m_pth = re.search(r'(?:value\s*=\s*|path\s*=\s*)?["\']([^"\']*)["\']', args)
                        if m_pth:
                            sub_path = m_pth.group(1).strip()
                        
                        m_name = re.search(r'(\w+)\s*\(', method_sig)
                        m_fn_name = m_name.group(1) if m_name else "handler"
                        
                        full_url = base_url
                        if verb == "MESSAGE":
                            full_url = sub_path
                            verb = "STOMP / WS"
                        else:
                            if sub_path:
                                if not full_url.endswith("/") and not sub_path.startswith("/"):
                                    full_url += "/" + sub_path
                                else:
                                    full_url += sub_path
                            if not full_url:
                                full_url = "/"
                            if not full_url.startswith("/"):
                                full_url = "/" + full_url
                        
                        methods.append({
                            "http": verb,
                            "url": full_url,
                            "preauth": preauth if preauth else "Mặc định (SecurityConfig)",
                            "method": m_fn_name
                        })
                i += 1
            
            result.append({
                "class": f.replace(".java", ""),
                "rel_path": os.path.relpath(path, ROOT).replace("\\", "/"),
                "base_url": base_url,
                "endpoints": methods
            })
    return result

ctrls = analyze_controllers()
with open("tools/controllers_detailed.json", "w", encoding="utf-8") as f:
    json.dump(ctrls, f, indent=2, ensure_ascii=False)

print(f"Total controllers analyzed: {len(ctrls)}")
for c in ctrls:
    print(f"{c['class']}: {len(c['endpoints'])} endpoints")
