"""Lists the app's regexes (Regex(...), Pattern.compile(...), "...".toRegex()) as "file:line<TAB>pattern", for icu_regex.c."""
import re,glob,sys
def unesc(s):
    out=[];i=0
    while i<len(s):
        c=s[i]
        if c=='\\' and i+1<len(s):
            d=s[i+1]; out.append({'n':'\n','t':'\t','\\':'\\','"':'"','$':'$',"'":"'"}.get(d,'\\'+d)); i+=2
        else: out.append(c); i+=1
    return ''.join(out)
# One pattern per line: a real line break or tab in a pattern is written as the regex escape (same meaning).
def one(p): return p.replace(chr(10), '\\n').replace(chr(13), '\\r').replace(chr(9), '\\t')

lit=r'"((?:\\.|[^"\\])*)"'
chain=r'((?:\s*\+?\s*"(?:\\.|[^"\\])*")+)'
for f in glob.glob(sys.argv[1]+'/**/*.kt',recursive=True):
    src=open(f).read()
    for m in re.finditer(r'(?:Regex|Pattern\.compile)\('+chain+r'\s*[,)]', src):
        parts=re.findall(lit,m.group(1)); p=''.join(unesc(x) for x in parts)
        if '${' in p or not p: continue
        print(f"{f.split('/')[-1]}:{src[:m.start()].count(chr(10))+1}\t{one(p)}")
    for m in re.finditer(r'(?:Regex|Pattern\.compile)\(\s*"""(.*?)"""', src, re.S):
        print(f"{f.split('/')[-1]}:{src[:m.start()].count(chr(10))+1}\t{one(m.group(1))}")
    for m in re.finditer(lit+r'\s*\.toRegex\(', src):
        p=unesc(m.group(1))
        if '${' in p or not p: continue
        print(f"{f.split('/')[-1]}:{src[:m.start()].count(chr(10))+1}\t{one(p)}")
