#!/usr/bin/env python3
"""Generate original 3.2-second format fixtures; requires ffmpeg, mutagen and Pillow."""
from pathlib import Path
from io import BytesIO
import base64
import struct
import subprocess
from PIL import Image
from mutagen.id3 import ID3, TIT2, TPE1, TPE2, TALB, TDRC, TRCK, TPOS, TCON, TCOM, APIC
from mutagen.mp4 import MP4, MP4Cover
from mutagen.oggopus import OggOpus
from mutagen.oggvorbis import OggVorbis
from mutagen.oggflac import OggFLAC
from mutagen.oggspeex import OggSpeex
from mutagen.wave import WAVE
from mutagen.aiff import AIFF
from mutagen.asf import ASF, ASFByteArrayAttribute
from mutagen.apev2 import APEv2, APEBinaryValue
from mutagen.flac import Picture

assets = Path(__file__).resolve().parents[1] / 'app/src/androidTest/assets'
image = BytesIO()
Image.new('RGB', (48, 48), '#2c70a0').save(image, format='PNG')
cover = image.getvalue()
common = {'title': ['Café 日本 🎵'], 'artist': ['Artist α', 'Artist β'],
          'albumartist': ['Album artist'], 'album': ['Native test'], 'date': ['2004-06-15'],
          'tracknumber': ['2/12'], 'discnumber': ['1/2'], 'genre': ['Rock', 'Jazz'], 'composer': ['Composer']}


def encode(name, codec, extra=()):
    file = assets / name
    subprocess.run(['ffmpeg', '-hide_banner', '-loglevel', 'error', '-y', '-f', 'lavfi', '-i',
                    'sine=frequency=440:sample_rate=44100', '-t', '3.2', '-map_metadata', '-1',
                    '-c:a', codec, *extra, str(file)], check=True)
    return file


def id3(tags):
    for frame in [TIT2(encoding=3, text=common['title']), TPE1(encoding=3, text=common['artist']),
                  TPE2(encoding=3, text=common['albumartist']), TALB(encoding=3, text=common['album']),
                  TDRC(encoding=3, text=common['date']), TRCK(encoding=3, text=common['tracknumber']),
                  TPOS(encoding=3, text=common['discnumber']), TCON(encoding=3, text=common['genre']),
                  TCOM(encoding=3, text=common['composer']), APIC(encoding=3, mime='image/png', type=3, data=cover)]:
        tags.add(frame)


for name, codec in [('native-aac.m4a', 'aac'), ('native-alac.m4a', 'alac')]:
    tags = MP4(encode(name, codec))
    tags.update({'\xa9nam': common['title'], '\xa9ART': common['artist'], 'aART': common['albumartist'],
                 '\xa9alb': common['album'], '\xa9day': common['date'], '\xa9gen': common['genre'],
                 '\xa9wrt': common['composer'], 'trkn': [(2, 12)], 'disk': [(1, 2)],
                 'covr': [MP4Cover(cover, imageformat=MP4Cover.FORMAT_PNG)]})
    tags.save()

file = encode('native-adts.aac', 'aac', ['-f', 'adts'])
tags = ID3(); id3(tags); tags.save(file, v2_version=4)

for name, codec, cls, extra in [('native-opus.opus', 'libopus', OggOpus, []),
                               ('native-vorbis.ogg', 'libvorbis', OggVorbis, []),
                               ('native-oggflac.oga', 'flac', OggFLAC, ['-f', 'ogg']),
                               ('native-speex.spx', 'libspeex', OggSpeex, ['-ar', '16000'])]:
    tags = cls(encode(name, codec, extra)); tags.update(common)
    picture = Picture(); picture.type = 3; picture.mime = 'image/png'; picture.data = cover
    tags['metadata_block_picture'] = [base64.b64encode(picture.write()).decode('ascii')]
    tags.save()

for name, codec, cls in [('native-pcm.wav', 'pcm_s16le', WAVE), ('native-aiff.aiff', 'pcm_s16be', AIFF)]:
    tags = cls(encode(name, codec))
    if tags.tags is None: tags.add_tags()
    id3(tags.tags); tags.save()

file = encode('native-wma.wma', 'wmav2')
tags = ASF(file)
for key, value in {'Title': common['title'], 'Author': common['artist'], 'WM/AlbumTitle': common['album'],
                   'WM/AlbumArtist': common['albumartist'], 'WM/Year': ['2004'], 'WM/TrackNumber': ['2'],
                   'WM/PartOfSet': ['1'], 'WM/Genre': common['genre'], 'WM/Composer': common['composer']}.items():
    tags[key] = value
picture = b'\x03' + struct.pack('<I', len(cover)) + 'image/png\0'.encode('utf-16-le') + b'\0\0' + cover
tags['WM/Picture'] = [ASFByteArrayAttribute(picture)]; tags.save()

file = encode('native-wavpack.wv', 'wavpack')
tags = APEv2(file)
for key, value in {'Title': common['title'], 'Artist': common['artist'], 'Album': common['album'],
                   'Album Artist': common['albumartist'], 'Year': common['date'], 'Track': common['tracknumber'],
                   'Disc': common['discnumber'], 'Genre': common['genre'], 'Composer': common['composer']}.items():
    tags[key] = value
tags['Cover Art (Front)'] = APEBinaryValue(b'cover.png\0' + cover); tags.save()

file = encode('native-trueaudio.tta', 'tta')
tags = ID3(); id3(tags); tags.save(file, v2_version=4)

metadata = [value for key, values in common.items() for value in ('-metadata', key + '=' + values[0])]
for name, codec in [('native-matroska.mka', 'flac'), ('native-webm.webm', 'libopus')]:
    encode(name, codec, metadata)

# A valid AMR-NB frame envelope, used only to test platform metadata fallback.
(assets / 'native-fallback.amr').write_bytes(b'#!AMR\n' + (b'\x04' + bytes(12)) * 160)
# Valid ProTracker module: one empty 64-row pattern, no samples. TagLib exposes
# channels/title but does not estimate a fixed sample rate or duration.
module = bytearray(1084 + 1024)
module[:11] = b'Native test'
module[950] = 1
module[1080:1084] = b'M.K.'
(assets / 'native-module.mod').write_bytes(module)

subprocess.run(['ffmpeg', '-hide_banner', '-loglevel', 'error', '-y', '-f', 'lavfi', '-i',
                'color=c=black:s=16x16:r=5', '-t', '0.2', '-an', '-c:v', 'libx264',
                str(assets / 'native-video-only.mp4')], check=True)
print('Generated AAC/ALAC/ADTS, Ogg codecs, WAV/AIFF, WMA, WavPack, TTA, Matroska/WebM, tracker and fallback fixtures.')
