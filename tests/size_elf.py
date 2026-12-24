"""Compare APK payloads and AArch64 runtime layouts. Python 3.10+, no external dependencies."""
from argparse import ArgumentParser
from collections import defaultdict
from hashlib import sha256
from pathlib import Path
from struct import unpack_from
import json
import re
import zipfile

ABI = 'lib/arm64-v8a/'
CV = 'libopencv_world4.so'
FIVE = {'libMaaFramework.so', 'libMaaControlUnit.so', 'libMaaCustomControlUnit.so',
        'libMaaUtils.so', 'libc++_shared.so'}
ELEVEN = FIVE | {CV, 'libfastdeploy_ppocr.so', 'libncnn.so', 'libonnxruntime.so',
                 'libdelta_worker.so', 'libstation.so'}
SKIP = re.compile(r'META-INF/(?:MANIFEST\.MF|[^/]+\.(?:SF|RSA|DSA|EC))')
DEBUG = {'.debug_abbrev', '.debug_info', '.debug_ranges', '.debug_str', '.debug_line', '.debug_loc'}
PINS = Path(__file__).resolve().parents[1] / 'tools' / 'native-size.json'


def check(ok, why):
    if not ok:
        raise ValueError(why)


def digest(data):
    return sha256(data).hexdigest().upper()


def chunk(data, start, size):
    check(0 <= start <= start + size <= len(data), 'out of bounds')
    return memoryview(data)[start:start + size]


def c_string(buf, offset):
    return buf[offset:buf.index(0, offset)].decode('ascii')


class Elf:
    def __init__(self, data):
        self.data = data
        check(data[:7] == b'\x7fELF\x02\x01\x01', 'expected ELF64 LE')
        typ, arch, ver, _, self.phoff, shoff, _, eh, ph, n, sh, count, names = unpack_from('<HHI3QI6H', data, 16)
        check((typ, arch, ver, eh, self.phoff, ph, sh) == (3, 183, 1, 64, 64, 56, 64), 'bad header')
        check(n and 0 < names < count and shoff % 8 == 0, 'invalid section table')
        self.program = [unpack_from('<II6Q', data, self.phoff + 56*i) for i in range(n)]
        self.sections = [unpack_from('<II4QII2Q', data, shoff + 64*i) for i in range(count)]
        check(self.sections[names][1] == 3, 'invalid shstrtab')
        strings = bytes(chunk(data, *self.sections[names][4:6]))
        self.names = [c_string(strings, sec[0]) for sec in self.sections]
        check(len(set(self.names)) == count and self.names[names] == '.shstrtab', 'bad section names')
        self.by_name = dict(zip(self.names, self.sections))
        for name, sec in self.by_name.items():
            _, kind, flags, va, off, size, link, info, align, _ = sec
            check(link < count and (not flags & 64 or info < count), 'bad section link ' + name)
            check(not align or (align & (align-1)) == 0, 'invalid sh_addralign')
            if kind != 8:
                chunk(data, off, size)
                check(not align or not off % align, 'bad alignment ' + name)
                if flags & 2:
                    check(any(t == 1 and p <= off and off+size <= p+length and addr-p == va-off
                              for t, _, p, addr, _, length, _, _ in self.program), 'unmapped ' + name)
        for t, _, off, va, _, size, mem, align in self.program:
            chunk(data, off, size)
            if t == 1:
                check(size <= mem and align >= 16384 and align & (align-1) == 0, 'bad LOAD')
                check((off-va) % align == 0 and all((off-va) % p == 0 for p in (4096, 16384)),
                      f'LOAD congruence offset={off:#x} vaddr={va:#x} align={align:#x}')
        dyn = self.by_name['.dynamic']
        check([(p[2], p[5]) for p in self.program if p[0] == 2] == [dyn[4:6]], 'PT_DYNAMIC mismatch')
        check(dyn[1] == 6 and self.names[dyn[6]] == '.dynstr', 'invalid dynamic links')
        check(self.names[self.by_name['.dynsym'][6]] == '.dynstr', 'invalid symbol table')
        check(dyn[5] >= 16 and not dyn[5] % 16 and dyn[9] == 16, 'dynamic table size')
        terminated = False
        self.needed = []
        strings = bytes(self.section('.dynstr'))
        for offset in range(dyn[4], dyn[4]+dyn[5], 16):
            kind, value = unpack_from('<qQ', data, offset)
            if kind == 1:
                self.needed.append(c_string(strings, value))
            if kind == 0:
                terminated = True
                break
        check(terminated, 'unterminated dynamic table')

    def section(self, name):
        return chunk(self.data, *self.by_name[name][4:6])

    def metadata(self, name):
        _, kind, flags, va, off, size, link, info, align, entry = self.by_name[name]
        return (kind, flags, va, size, self.names[link], self.names[info] if flags & 64 else info,
                align, entry)



def compare_elf(name, original, candidate, strip='original'):
    a, b = Elf(original), Elf(candidate)
    check(len(a.program) == len(b.program), 'program count')
    allowed = set(DEBUG)
    if strip == 'unneeded':
        allowed |= {'.strtab', '.symtab'}
    removed = set(a.names)-set(b.names)
    check(not set(b.names)-set(a.names) and removed <= allowed, 'unexpected sections')
    check({key for key, sec in a.by_name.items() if sec[2] & 2} ==
          {key for key, sec in b.by_name.items() if sec[2] & 2}, 'allocated section set')
    check(a.needed == b.needed, 'DT_NEEDED')
    # e_shoff, e_shnum and e_shstrndx may change after removing non-allocated sections.
    normal = bytearray(candidate)
    for start, end in [(40, 48), (60, 64)]:
        normal[start:end] = original[start:end]
    check(normal[:64] == original[:64], 'ELF header outside section-table fields')
    for i, (p, q) in enumerate(zip(a.program, b.program)):
        check(p == q, f'changed program header {i}')
    for i, (p, q) in enumerate(zip(a.program, b.program)):
        check(chunk(original, p[2], p[5]) == chunk(normal, q[2], q[5]), f'segment bytes {i}')
    allocated = 0
    for key in b.names:
        u, v = a.by_name[key], b.by_name[key]
        if not u[2] & 2 and not v[2] & 2:
            if key in ('.shstrtab', '.symtab', '.strtab'):
                continue
        else:
            allocated += 1
            check(u[4] == v[4],
                  'unexpected section movement ' + key)
        check(a.metadata(key) == b.metadata(key), 'attributes ' + key)
        if u[1] != 8:
            check(a.section(key) == b.section(key), 'section bytes ' + key)
    if strip == 'original':
        check(original == candidate, 'unexpected modification')
    else:
        check(not set(b.names) & allowed, 'unstripped sections')
    return dict(allocated=allocated, program_headers=len(b.program),
                load_segments=sum(1 for p in b.program if p[0] == 1),
                removed=sorted(removed), needed=b.needed,
                build_id=bytes(b.section('.note.gnu.build-id'))[16:].hex() if '.note.gnu.build-id' in b.names else None,
                dynsym=b.by_name['.dynsym'][5] // 24, text_sha256=digest(b.section('.text')))


def entries(z):
    all_names = z.namelist()
    check(len(set(n.lower() for n in all_names)) == len(all_names), 'duplicate ZIP member')
    signature = {n for n in all_names if SKIP.fullmatch(n)}
    check(not signature, 'expected unsigned APK')
    names = set(all_names)-signature
    check({n for n in names if n.startswith('lib/') and not n.endswith('/')} ==
          {ABI+n for n in ELEVEN}, 'eleven libraries')
    check(z.getinfo('resources.arsc').compress_type == zipfile.ZIP_STORED, 'compressed resources.arsc')
    for info in z.infolist():
        z.fp.seek(info.header_offset)
        header = z.fp.read(30)
        check(header[:4] == b'PK\x03\x04' and unpack_from('<H', header, 8)[0] == info.compress_type, 'local header')
        offset = info.header_offset + 30 + sum(unpack_from('<HH', header, 26))
        if info.compress_type == zipfile.ZIP_STORED and not info.is_dir():
            check(not offset % 4, 'unaligned entry ' + info.filename)
    return names


def verify(base, target, mode):
    pins = json.loads(PINS.read_text('utf-8'))
    check(set(pins) == FIVE, 'unexpected pins')
    change = FIVE if mode == 'Slim' else set()
    report = dict(mode=mode, base_sha256=digest(base.read_bytes()), sha256=digest(target.read_bytes()),
                  apk=target.stat().st_size, files={}, libs={})
    files, libs = report['files'], report['libs']
    with zipfile.ZipFile(base) as a, zipfile.ZipFile(target) as b:
        items = entries(a)
        check(items == entries(b), 'APK file set')
        for key in sorted(items):
            before, after = a.read(key), b.read(key)
            info = b.getinfo(key)
            name = key[len(ABI):] if key.startswith(ABI) and not key.endswith('/') else ''
            check(info.compress_type == a.getinfo(key).compress_type, f'compression type changed {key}')
            if name not in change:
                check(before == after, f'payload differs {key}')
            files[key] = dict(sha256=digest(after), size=len(after), zipped=info.compress_size)
            if not name:
                continue
            check(info.compress_type == zipfile.ZIP_DEFLATED, 'compression ' + name)
            method = 'original' if name not in change else 'unneeded'
            libs[name] = compare_elf(name, before, after, method)
            if name in pins:
                check(digest(before) == pins[name]['original'] and digest(after) == pins[name][method],
                      'unapproved pair ' + name)
            libs[name].update(method=method, before=len(before), after=len(after),
                              saved=len(before)-len(after), apk_saved=a.getinfo(key).compress_size-info.compress_size)
        indexed = {}
        for line in b.read('assets/maa.index').decode('ascii').splitlines():
            sha, asset, path = line.split(' ')
            rec = files['assets/'+asset]
            check(rec['sha256'] == sha.upper() and path not in indexed, 'invalid Maa index')
            indexed[path] = rec['size']
        check(len(indexed) == 23, 'index count')
        report.update(released=indexed, release_bytes=sum(indexed.values()))
        groups = defaultdict(list)
        for key, rec in files.items():
            groups[rec['sha256']].append(key)
        report['duplicates'] = [g for g in groups.values() if len(g)>1]
        framework = Elf(b.read(ABI+'libMaaFramework.so'))
        for sym in (b'MaaCustomControlUnit', b'MaaCustomControlUnitCreate', b'MaaCustomControlUnitDestroy'):
            check(sym+b'\0' in framework.section('.rodata').tobytes(), 'custom loader name')
    report['lib_bytes'] = sum(lib['after'] for lib in libs.values())
    report['subtotal'] = report['apk'] + report['lib_bytes']
    return report


if __name__ == '__main__':
    parser = ArgumentParser()
    parser.add_argument('base', type=Path)
    parser.add_argument('candidate', type=Path)
    parser.add_argument('mode', choices=('Original','Slim'))
    parser.add_argument('--json', type=Path)
    args = parser.parse_args()
    result = verify(args.base, args.candidate, args.mode)
    if args.json:
        with args.json.open('x', encoding='utf-8') as stream:
            json.dump(result, stream, indent=2, ensure_ascii=False)
    print(f"PASS {args.mode} entries={len(result['files'])} libs={len(result['libs'])} "
          f"apk={result['apk']} libs_bytes={result['lib_bytes']} "
          f"subtotal={result['subtotal']} released={result['release_bytes']} SHA256={result['sha256']}")
