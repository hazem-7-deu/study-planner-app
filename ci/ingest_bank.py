#!/usr/bin/env python3
"""Ingest a finished bank JSON into the app.

Takes: a bank JSON in the shape the app already reads - raw JSON, or the shipped form
       window.KAYAN_BANK=<json>;  -  as { "<book>": { "units": { "<unit>": { "q": [ {...} ] } } } },
       each question carrying i (id), t (text), l (lesson), s (sub), c (options, may be absent),
       k (index of the right option in c), a (the book's answer text), w (explanation), e (essay).
       Usage: python3 ci/ingest_bank.py <bank.json> <version>   e.g. ... new-bank.json 2.43

Refuses: any "ans" key, a question with no "a" key, an empty answer on anything but an essay with no
       options, an answer index outside the option list (none is allowed for a text-only question),
       duplicate ids inside a book, an empty question text, and any extraction note ("غير واضح",
       "يُستكمل", "سؤال ساقط", ...) left in displayed text. On a refusal it writes nothing.

Writes only on success: app/src/main/assets/app/kayan-bank-<ver>.js, the script tag and APP_VERSION
       in index.html, and APP_VERSION in ci/build.sh. It does not build, commit, push or tag.
"""

import json, re, sys, os

HERE = os.path.dirname(os.path.abspath(__file__))
# in the repo the script sits in ci/; in my working copy it sits beside sp/
ROOT = os.path.dirname(HERE) if os.path.basename(HERE) == 'ci' else HERE + '/sp'
ASSETS = ROOT + '/app/src/main/assets/app'
NOTES = ['غير واضح', 'غير مقروء', 'يُراجع', 'التفريغ', 'اللقطة', 'غير مسموع', 'يُستكمل', 'سؤال ساقط']

def load(path):
    s = open(path, encoding='utf-8').read()
    if s.lstrip().startswith('{'):
        return json.loads(s)
    return json.loads(s[s.index('{'):s.rindex('}')+1])

def main():
    if len(sys.argv) != 3:
        sys.exit(__doc__)
    bank_path, ver = sys.argv[1], sys.argv[2].lstrip('v')
    slug = ver.replace('.', '')   # kayan-bank-243.js for version 2.43
    d = load(bank_path)
    problems = []
    for book, b in d.items():
        if 'units' not in b:
            problems.append(f'{book}: no "units"'); continue
        seen = set()
        for unit, uv in b['units'].items():
            qs = uv.get('q') or []
            for q in qs:
                i = q.get('i')
                if not i or not str(i).strip(): problems.append(f'{book}/{unit}: question without id')
                if i in seen: problems.append(f'{book}: duplicate id {i}')
                seen.add(i)
                if not (q.get('t') or '').strip(): problems.append(f'{book}/{i}: empty question text')
                if 'ans' in q: problems.append(f'{book}/{i}: carries "ans"')
                if 'a' not in q: problems.append(f'{book}/{i}: no "a" key')
                a = (q.get('a') or '').strip()
                c = q.get('c')
                if not a and (c or not q.get('e')):
                    problems.append(f'{book}/{i}: empty answer on a question that is not an essay without options')
                if c:
                    k = q.get('k')
                    if k is None:
                        # text-only question: the book's answer is prose, so no option is ticked
                        if not a:
                            problems.append(f'{book}/{i}: options but neither an answer index nor answer text')
                    elif not isinstance(k, int) or not (0 <= k < len(c)):
                        problems.append(f'{book}/{i}: answer index {k!r} outside {len(c)} options')
                blob = ' '.join([q.get('t') or ''] + list(c or []) + [q.get('w') or '', a])
                for n in NOTES:
                    if n in blob: problems.append(f'{book}/{i}: extraction note "{n}" in displayed text')
            print(f'{book} / {unit}: {len(qs)}')
        print(f'{book}: {len(seen)} questions total')
    if problems:
        print('\nREFUSED — %d problem(s):' % len(problems))
        for p in problems[:60]: print('  ' + p)
        sys.exit(1)
    out = ASSETS + f'/kayan-bank-{slug}.js'
    with open(out, 'w', encoding='utf-8') as f:
        f.write('window.KAYAN_BANK=' + json.dumps(d, ensure_ascii=False, separators=(',', ':')) + ';')
    html = open(ASSETS + '/index.html', encoding='utf-8').read()
    html = re.sub(r'kayan-bank-[0-9.]+\.js', f'kayan-bank-{slug}.js', html)
    html = re.sub(r'var APP_VERSION="[^"]*"', f'var APP_VERSION="{ver}"', html)
    open(ASSETS + '/index.html', 'w', encoding='utf-8').write(html)
    build = ROOT + '/ci/build.sh'
    s = open(build, encoding='utf-8').read()
    s = re.sub(r'^APP_VERSION=.*$', f'APP_VERSION={ver}', s, count=1, flags=re.M)
    open(build, 'w', encoding='utf-8').write(s)
    print(f'\nwrote {out}\nindex.html -> kayan-bank-{slug}.js, APP_VERSION {ver}, ci/build.sh APP_VERSION={ver}')
    print('nothing was built, committed or published')

if __name__ == '__main__':
    main()
