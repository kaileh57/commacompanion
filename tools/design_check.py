"""Fast local checks for the design brief.

python3 tools/design_check.py            every UI file (Gradle :android:designCheck)
python3 tools/design_check.py FILE...    only the named files
python3 tools/design_check.py --hook     the file named by a Claude Code PostToolUse payload on stdin
"""
from pathlib import Path
import json, re, sys

root = Path(__file__).resolve().parents[1]
base = root / 'android/src/main/kotlin/app/comma'
folders = ['ui', 'devices', 'drives', 'navigation', 'stage']
generated = {'Palette.kt', 'Design.kt'}
rows = r'\b(?:Label|Item|Toggle|ActionButton|SheetTitle|Section|Entry)\('

checks = [
    (r'Color\(0x[\da-fA-F]{6}|#[\da-fA-F]{6}', 'use a palette token'),
    (r'\d+\.sp\b|fontSize\s*=', 'use the type scale'),
    (r'Brush\.(?:linear|horizontal|radial|vertical|sweep)Gradient', 'flat surfaces only'),
    (rows + r'.*?"[^"\n]{46,}"', 'shorten row copy'),
    (r'\.uppercase\(\)|letterSpacing\s*=', 'sentence case, standard tracking'),
    (rows + r'.*?"[A-Z]{3,}(?: [A-Z&]{2,})+"', 'sentence case, standard tracking'),
    (r'rememberInfiniteTransition|infiniteRepeatable', 'motion only for real state changes'),
    (rows + r'.*?"(?:Step \d|0\d\b)', 'no step numbers'),
]
# A literal dp is fine as a breakpoint in a comparison. Anywhere else it has to sit on the 4 dp grid.
dp = re.compile(r'(?<![\w.])(\d+(?:\.\d+)?)\.dp\b')
comparison = re.compile(r'[<>]=?\s*$')


def scan(path):
    errors = []
    lines = path.read_text().splitlines()
    name = path.relative_to(root)
    if len(lines) > 200:
        errors.append(f'{name}: split component ({len(lines)} lines)')
    for n, raw in enumerate(lines, 1):
        line = re.sub(r'\$\{[^}]+\}', 'value', raw)
        for pattern, message in checks:
            if re.search(pattern, line):
                errors.append(f'{name}:{n}: {message}')
        for match in dp.finditer(line):
            value = float(match.group(1))
            stroke = value in (.5, 1, 2)
            if value % 4 and not stroke and not comparison.search(line[:match.start()]):
                errors.append(f'{name}:{n}: {match.group(0)} is off the spacing scale')
    return errors


def covered(path):
    path = path.resolve()
    return (path.suffix == '.kt' and path.name not in generated and path.exists()
            and any(path.parent == base / folder for folder in folders))


def main(argv):
    hook = argv[:1] == ['--hook']
    if hook:
        try:
            payload = json.load(sys.stdin)
        except ValueError:
            return 0
        target = (payload.get('tool_input') or {}).get('file_path')
        files = [Path(target)] if target else []
    elif argv:
        files = [Path(a) for a in argv]
    else:
        files = [p for folder in folders for p in sorted((base / folder).glob('*.kt'))]
    errors = [e for path in files if covered(path) for e in scan(path)]
    if errors:
        print(*errors, sep='\n', file=sys.stderr if hook else sys.stdout)
        return 2 if hook else 1
    if not hook:
        print('Design checks passed')
    return 0


if __name__ == '__main__':
    sys.exit(main(sys.argv[1:]))
