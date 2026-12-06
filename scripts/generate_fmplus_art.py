"""Generate the mod's small, grid-aligned FM+ circuit and rack textures."""
from pathlib import Path
import json
import struct
import zlib

ROOT = Path(__file__).resolve().parents[1] / 'src/main/resources/assets/radio'

class Canvas:
    def __init__(self, size, background=(0, 0, 0, 0)):
        self.size = size
        self.pixels = [background] * (size * size)
    def rect(self, x, y, w, h, color):
        if len(color) == 3:
            color = (*color, 255)
        for yy in range(y, y+h):
            for xx in range(x, x+w):
                self.pixels[yy*self.size+xx] = color
    def save(self, path):
        def chunk(tag, data):
            return struct.pack('>I', len(data)) + tag + data + struct.pack('>I', zlib.crc32(tag+data))
        raw = b''.join(b'\0'+bytes(v for pixel in self.pixels[y*self.size:(y+1)*self.size] for v in pixel) for y in range(self.size))
        path.write_bytes(b'\x89PNG\r\n\x1a\n'+chunk(b'IHDR', struct.pack('>IIBBBBB',self.size,self.size,8,6,0,0,0))+chunk(b'IDAT',zlib.compress(raw))+chunk(b'IEND',b''))

for prefix, accent in [('fm_plus', (60, 225, 213)), ('efm_plus', (180, 140, 255))]:
    c = Canvas(32)
    # Plug-in encoder board, with edge contacts and a central DSP chip.
    c.rect(5, 4, 22, 23, (12, 28, 36)); c.rect(6, 5, 20, 21, (28, 72, 72) if prefix=='fm_plus' else (60, 42, 88))
    for x in range(8, 25, 4):
        c.rect(x, 26, 2, 4, (232, 189, 83)); c.rect(x, 7, 1, 17, accent)
    c.rect(10, 9, 13, 13, (10, 17, 27)); c.rect(11, 10, 11, 11, (54, 62, 79))
    c.rect(13, 12, 2, 7, accent); c.rect(15, 12, 3, 2, accent); c.rect(15, 15, 2, 2, accent)
    c.rect(21, 4, 9, 9, (9, 17, 27)); c.rect(24, 5, 2, 7, accent); c.rect(22, 8, 7, 2, accent)
    if prefix == 'efm_plus': c.rect(7, 6, 2, 2, (246, 231, 255))
    c.save(ROOT/'textures/item'/f'{prefix}_upgrade.png')
    (ROOT/'models/item'/f'{prefix}_upgrade.json').write_text(json.dumps({'parent':'minecraft:item/generated','textures':{'layer0':f'radio:item/{prefix}_upgrade'}},indent=2)+'\n')
    for face in ['front','side','top']:
        c = Canvas(32, (33, 39, 49, 255)); c.rect(1, 1, 30, 30, (56, 65, 77)); c.rect(2, 2, 28, 28, (40, 48, 60))
        for x in [2,28]:
            for y in [2,28]: c.rect(x,y,2,2,(145,155,165))
        if face=='front':
            c.rect(4,5,24,12,(8,17,27)); c.rect(5,6,22,2,accent)
            for x,h in [(7,3),(10,5),(13,6),(16,5),(19,3)]: c.rect(x,15-h,2,h,accent)
            c.rect(24,10,1,5,accent); c.rect(22,12,5,1,accent)
            c.rect(4,20,24,1,accent)
            for x in range(5,25,3): c.rect(x,23,1,4,(12,19,28))
            c.rect(26,24,2,2,accent)
        else:
            c.rect(4,5,24,2,accent)
            for y in range(11,27,3): c.rect(6,y,20,1,(16,24,34))
        c.save(ROOT/'textures/block'/f'{prefix}_transmitter_{face}.png')
    (ROOT/'models/block'/f'{prefix}_transmitter.json').write_text(json.dumps({'parent':'minecraft:block/orientable','textures':{face:f'radio:block/{prefix}_transmitter_{face}' for face in ['front','side','top']}},indent=2)+'\n')
variants={}
for upgrade,model in enumerate(['transmitter','fm_plus_transmitter','efm_plus_transmitter']):
    for facing,rotation in [('north',0),('east',90),('south',180),('west',270)]:
        variants[f'facing={facing},upgrade={upgrade}']={'model':f'radio:block/{model}',**({'y':rotation} if rotation else {})}
(ROOT/'blockstates/transmitter.json').write_text(json.dumps({'variants':variants},indent=2)+'\n')
p=ROOT/'lang/en_us.json'; data=json.loads(p.read_text())
data['tooltip.radio.fm_plus_upgrade']='Right-click an FM transmitter to install MP3 digital sidebands. Keeps its settings.'
data['tooltip.radio.efm_plus_upgrade']='Right-click an FM transmitter to install Opus-rate digital sidebands. Keeps its settings.'
p.write_text(json.dumps(data,indent=2,ensure_ascii=False)+'\n')
