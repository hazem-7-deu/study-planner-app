#!/usr/bin/env python3
"""Apply a corrections patch to the shipped bank, then run the ingest gate.

Takes: a patch JSON keyed by question id, and the version to produce.
       python3 ci/apply_patch.py patch.json 2.43            # dry run: show the diff, change nothing
       python3 ci/apply_patch.py patch.json 2.43 --apply    # apply, then run ci/ingest_bank.py

The patch may be any of these shapes (all keyed by question id):
  { "<id>": { "c": ["…","…","…","…"], "k": 1 } }
  { "fixes": { "<id>": {...} } }   or   { "questions": {...} }
  [ { "i": "<id>", "c": [...], "k": 1 } ]
Each entry may carry:
  c  the corrected option list, same length as the current one, in the same order
  k  the corrected answer letter: 0-based index, or one of أ ب ج د
  a  the corrected answer text (otherwise, when k moves, the text is rebuilt from the new letter and
     that option so the tick and the printed answer cannot disagree)
  allow_resize: true  only when an option is genuinely being added or removed

Refuses: an unknown id, an id that appears twice, an option list of a different length without
allow_resize, an answer letter outside the options, and an empty option string.
Nothing is written in a dry run, and nothing is built, committed, pushed or tagged here.
"""
import json, os, re, subprocess, sys

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(HERE) if os.path.basename(HERE) == 'ci' else HERE + '/sp'
ASSETS = os.path.join(ROOT, 'app/src/main/assets/app')
LETTERS = 'أبجد'

def current_bank():
    names = sorted(n for n in os.listdir(ASSETS) if re.fullmatch(r'kayan-bank-\d+\.js', n))
    if not names:
        sys.exit('no kayan-bank-<n>.js in ' + ASSETS)
    return os.path.join(ASSETS, names[-1])

def load_bank(path):
    s = open(path, encoding='utf-8').read()
    return json.loads(s[s.index('{'):s.rindex('}')+1])

def entries(patch):
    if isinstance(patch, list):
        out = []
        for e in patch:
            if not isinstance(e, dict) or 'i' not in e:
                sys.exit('list entry without "i": %r' % (e,))
            d = dict(e); d.pop('i')
            out.append((e['i'], d))
        return out
    if not isinstance(patch, dict):
        sys.exit('patch must be an object or a list')
    for key in ('fixes', 'questions'):
        if key in patch and isinstance(patch[key], dict):
            patch = patch[key]
            break
    out = []
    for qid, d in patch.items():
        if not isinstance(d, dict):
            sys.exit('entry for %s is not an object' % qid)
        out.append((qid, d))
    return out

def main():
    args = [a for a in sys.argv[1:] if not a.startswith('--')]
    apply = '--apply' in sys.argv
    if not args:
        sys.exit(__doc__)
    patch_path = args[0]
    version = args[1] if len(args) > 1 else None
    bank_path = args[2] if len(args) > 2 else current_bank()
    bank = load_bank(bank_path)
    where = {}
    for book, b in bank.items():
        for unit, uv in b['units'].items():
            for q in uv.get('q') or []:
                where.setdefault(q['i'], []).append((book, unit, q))
    problems, changes = [], []
    for qid, fix in entries(json.load(open(patch_path, encoding='utf-8'))):
        hits = where.get(qid) or []
        if not hits:
            problems.append('%s: no question with that id' % qid); continue
        if len(hits) > 1:
            problems.append('%s: id appears %d times' % (qid, len(hits))); continue
        book, unit, q = hits[0]
        old_c = list(q.get('c') or [])
        old_k = q.get('k')
        old_a = q.get('a') or ''
        new_c = fix.get('c')
        if new_c is not None:
            if not isinstance(new_c, list) or not all(isinstance(x, str) for x in new_c):
                problems.append('%s: "c" must be a list of strings' % qid); continue
            if any(not x.strip() for x in new_c):
                problems.append('%s: empty option text' % qid); continue
            if len(new_c) != len(old_c) and not fix.get('allow_resize'):
                problems.append('%s: %d options in the patch, %d in the bank (set allow_resize to change that)'
                                % (qid, len(new_c), len(old_c))); continue
            new_c = new_c
        else:
            new_c = old_c
        new_k = old_k
        if 'k' in fix:
            kv = fix['k']
            if isinstance(kv, str) and kv.strip() in LETTERS:
                new_k = LETTERS.index(kv.strip())
            elif isinstance(kv, int):
                new_k = kv
            else:
                problems.append('%s: "k" must be an index or one of أ ب ج د' % qid); continue
            if new_c and not (0 <= new_k < len(new_c)):
                problems.append('%s: answer letter outside the %d options' % (qid, len(new_c))); continue
        new_a = fix.get('a')
        if new_a is None:
            if new_k != old_k and new_c and re.match(r'^[أبجد]\)', old_a.strip()):
                new_a = '%s) %s.' % (LETTERS[new_k], new_c[new_k].rstrip('.').strip())
            else:
                new_a = old_a
        changed_opts = [(LETTERS[i], old_c[i] if i < len(old_c) else '', new_c[i])
                        for i in range(max(len(old_c), len(new_c)))
                        if (old_c[i] if i < len(old_c) else '') != (new_c[i] if i < len(new_c) else '')]
        changes.append({'id': qid, 'book': book, 'unit': unit, 'opts': changed_opts,
                        'old_k': old_k, 'new_k': new_k, 'old_a': old_a, 'new_a': new_a})
        if apply:
            q['c'] = new_c
            if new_c:
                q['k'] = new_k
            if new_a != old_a:
                q['a'] = new_a
    if problems:
        print('REFUSED — %d problem(s):' % len(problems))
        for p in problems: print('  ' + p)
        sys.exit(1)
    print('%d correction(s)' % len(changes))
    for c in changes:
        print('  %s (%s / %s)' % (c['id'], c['book'], c['unit']))
        for letter, old, new in c['opts']:
            print('    %s: %r -> %r' % (letter, old, new))
        if c['old_k'] != c['new_k']:
            print('    answer letter: %s -> %s' % (c['old_k'], c['new_k']))
        if c['old_a'] != c['new_a']:
            print('    answer text: %r -> %r' % (c['old_a'], c['new_a']))
    if not apply:
        print('\ndry run: nothing written. Add --apply to write and run the ingest gate.')
        return
    tmp = '/tmp/bank-after-patch.json'
    json.dump(bank, open(tmp, 'w', encoding='utf-8'), ensure_ascii=False)
    if not version:
        print('\napplied to %s. Give a version to run the ingest gate and produce the asset:' % bank_path)
        print('  python3 ci/apply_patch.py %s 2.43 --apply' % patch_path)
        return
    r = subprocess.run([sys.executable, os.path.join(HERE, 'ingest_bank.py'), tmp, version])
    if r.returncode != 0:
        sys.exit(r.returncode)
    print('\nready to publish %s. Nothing was built, committed, pushed or tagged.' % version)

if __name__ == '__main__':
    main()
