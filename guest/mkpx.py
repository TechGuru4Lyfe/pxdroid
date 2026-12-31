#!/usr/bin/env python3
"""Makes app/src/main/assets/px-disk.bin: a small disk (GPT, gzip) with two ext4 partitions.
 metadata  empty, Android 11 wants it
 odm       the "vendor's vendor" partition Android 8.0+ looks for by itself: model name, startup additions
The app fills px.prop and px.fstab in place, so those two are single 4096-byte blocks with a marker. Needs mke2fs."""
import gzip, os, shutil, struct, subprocess, sys, tempfile, zlib
here = os.path.dirname(os.path.abspath(__file__))
M = 1 << 20

def ext4(size, label, tree=None):
    f = tempfile.mktemp()
    open(f, 'wb').truncate(size)
    subprocess.check_call(['mke2fs', '-q', '-t', 'ext4', '-b', '4096', '-I', '256', '-m', '0', '-L', label,
                           '-O', '^metadata_csum,^64bit,^orphan_file,^metadata_csum_seed,^has_journal,^resize_inode', '-E', 'root_owner=0:0']
                          + (['-d', tree] if tree else []) + [f],
                          env=dict(os.environ, E2FSPROGS_FAKE_TIME='1577836800'))
    d = open(f, 'rb').read(); os.unlink(f); return d

t = tempfile.mkdtemp()
os.makedirs(t + '/etc/init')
for n in ('prop', 'fstab'):
    open(f'{t}/etc/px.{n}', 'w').write((f'#PXDROID:{n}:').ljust(4095, '#') + '\n')
shutil.copy(here + '/px/px.rc', t + '/etc/init/px.rc')
shutil.copy(here + '/px/px.sh', t + '/etc/px.sh')
shutil.copy(here + '/px/px.jar', t + '/etc/px.jar')
for a in ('default.prop', 'build.prop', 'etc/build.prop'):      # one file, three names: init does not follow symlinks here
    os.link(f'{t}/etc/px.prop', f'{t}/{a}')
subprocess.check_call(['chmod', '-R', 'u=rwX,go=rX', t]); subprocess.call(['chown', '-R', '0:0', t])
parts = [(b'metadata', ext4(16 * M, 'metadata')), (b'odm', ext4(2 * M, 'odm', t))]
shutil.rmtree(t)

size = M + sum(len(p) for _, p in parts) + M
disk = bytearray(size); at = M; table = b''
for i, (n, p) in enumerate(parts):
    disk[at:at + len(p)] = p
    table += bytes.fromhex('af3dc60f838472478e793d69d8477de4') + bytes([i + 1]) * 16 \
        + struct.pack('<QQQ', at // 512, (at + len(p)) // 512 - 1, 0) + n.decode().encode('utf-16le').ljust(72, b'\0')
    at += len(p)
table = table.ljust(128 * 128, b'\0')
last = size // 512 - 1
def header(me, other, tab):
    h = struct.pack('<8sIIIIQQQQ16sQIII', b'EFI PART', 0x10000, 92, 0, 0, me, other, 34, last - 33, b'\7' * 16, tab, 128, 128, zlib.crc32(table))
    return h[:16] + struct.pack('<I', zlib.crc32(h)) + h[20:]
disk[446:462] = struct.pack('<B3sB3sII', 0, b'\0\2\0', 0xee, b'\xff\xff\xff', 1, last); disk[510:512] = b'\x55\xaa'
disk[512:512 + 92] = header(1, last, 2); disk[1024:1024 + len(table)] = table
disk[last * 512:last * 512 + 92] = header(last, 1, last - 32); disk[(last - 32) * 512:(last - 32) * 512 + len(table)] = table
out = sys.argv[1] if len(sys.argv) > 1 else here + '/../app/src/main/assets/px-disk.bin'
open(out, 'wb').write(gzip.compress(bytes(disk), 9, mtime=0))
print(out, os.path.getsize(out), 'bytes; markers at', [disk.find(f'#PXDROID:{n}:'.encode()) for n in ('prop', 'fstab')])
