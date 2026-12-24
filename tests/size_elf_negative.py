"""Mutate copies in RAM to exercise size_elf.py. CLI expects Original and Slim APKs."""
from argparse import ArgumentParser
from pathlib import Path
from struct import pack_into, unpack_from
import zipfile

from size_elf import ABI, CV, Elf, check, compare_elf, entries, verify


def reject(label, function, expected):
    try:
        function()
    except ValueError as exc:
        check(expected in str(exc), label + ': ' + str(exc))
        print(f'PASS rejected {label} ({exc})')
    else:
        raise ValueError('accepted ' + label)


def probe(base, target):
    verify(base, target, 'Slim')
    with zipfile.ZipFile(base) as a, zipfile.ZipFile(target) as b:
        cv = a.read(ABI+CV)
        slim = b.read(ABI+CV)
        elf = Elf(slim)
        for section in ('.text', '.dynsym', '.note.android.ident'):
            data = bytearray(slim)
            data[elf.by_name[section][4]+1] ^= 1
            reject(section, lambda: compare_elf(CV, cv, data), 'segment bytes')
        data = bytearray(slim)
        pos = bytes(elf.section('.dynstr')).index(elf.needed[0].encode('ascii') + b'\0')
        data[elf.by_name['.dynstr'][4]+pos] ^= 1
        reject('soname dependency', lambda: compare_elf(CV, cv, data), 'DT_NEEDED')
        controller = 'libMaaControlUnit.so'
        data = bytearray(b.read(ABI+controller))
        data[Elf(data).by_name['.note.gnu.build-id'][4]+16] ^= 1
        reject('build ID', lambda: compare_elf(controller, a.read(ABI+controller), data, 'unneeded'), 'segment bytes')
        data = bytearray(slim)
        data[24] ^= 1
        reject('entry', lambda: compare_elf(CV, cv, data), 'ELF header')
        ph = elf.phoff + 56*8
        check(elf.program[8][0] == 1, 'expected OpenCV PT_LOAD')
        data = bytearray(slim)
        pack_into('<Q', data, ph+48, 4096)
        reject('4K-only LOAD', lambda: Elf(data), 'bad LOAD')
        data = bytearray(slim)
        pack_into('<Q', data, ph+48, 1 << 25)
        reject('incongruent LOAD', lambda: Elf(data), 'LOAD congruence')
        data = bytearray(slim)
        data[ph+4] ^= 1
        reject('permissions', lambda: compare_elf(CV, cv, data), 'changed program header')
        data = bytearray(slim)
        shoff = unpack_from('<Q', slim, 40)[0]
        data[shoff+64*elf.names.index('.text')+8] ^= 2
        reject('unallocated code', lambda: compare_elf(CV, cv, data), 'allocated section set')
        reject('missing dynamic custom controller',
               lambda: omit(b, ABI+'libMaaCustomControlUnit.so'), 'eleven libraries')
        reject('missing executable', lambda: omit(b, ABI+'libdelta_worker.so'), 'eleven libraries')
        reject('missing bridge', lambda: omit(b, ABI+'libstation.so'), 'eleven libraries')
        reject('duplicate name', lambda: duplicate(b), 'duplicate ZIP member')
        reject('compressed resources', lambda: change_type(b), 'compressed resources.arsc')
    print('PASS original input and Slim APK unchanged, mutations only in memory')


def omit(z, key):
    f = z.getinfo(key)
    z.filelist.remove(f)
    try:
        entries(z)
    finally:
        z.filelist.append(f)


def duplicate(z):
    z.filelist.append(z.filelist[0])
    try:
        entries(z)
    finally:
        z.filelist.pop()


def change_type(z):
    f = z.getinfo('resources.arsc')
    old = f.compress_type
    try:
        f.compress_type = zipfile.ZIP_DEFLATED
        entries(z)
    finally:
        f.compress_type = old


if __name__ == '__main__':
    parser = ArgumentParser()
    parser.add_argument('original', type=Path)
    parser.add_argument('slim', type=Path)
    args = parser.parse_args()
    probe(args.original, args.slim)
