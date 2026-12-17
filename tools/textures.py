from pathlib import Path
from PIL import Image, ImageDraw, ImageEnhance

root = Path(__file__).resolve().parents[1]
out = root / 'src/main/resources/assets/advancedcraftingstation/textures/block'
out.mkdir(parents=True, exist_ok=True)
palette = dict(zip('0123456789abcde', '301c13 472b1b 604026 79502d 926035 a87340 be8b4e d29f5b e5b776 f1ce8b 503124 8b482b ab5a32 c67842 df9655'.split()))
palette.update(s='51473d', i='958e7f', h='d9d5c6')

def tile(name, rows):
    assert len(rows)==16 and all(len(row)==16 for row in rows), rows
    image=Image.new('RGB',(16,16))
    image.putdata([tuple(bytes.fromhex(palette[c])) for row in rows for c in row])
    image.save(out/(name+'.png'))
    return image

top=tile('top',[
'1233223443322331',
'2857766777677582',
'36edd1ddd1edd163',
'37dcd1cdd1dcd173',
'26ccc1ccd1ccb162',
'2511111111111163',
'36edd1ddd1edd173',
'37dcd1dcc1dcc173',
'46ccc1ccd1ccb164',
'3611111111111153',
'25ddd1edd1ddd162',
'36dcd1cdd1cdc173',
'37ccc1ccd1ccb173',
'3611111111111163',
'2856677676677582',
'1233243334322331'])

rim=['3455543445544553','5677766776677765','2322223322222322']
foot=['2411111111111142','3513454445443153','2212222222222122']
front=tile('front',rim+[
'2416667766776142',
'3517888888877153',
'3517662002667153',
'2416553883556142',
'3415552112555143',
'2311111111111132',
'3517887878887153',
'3417662002667143',
'2516553883556152',
'3415552112555143']+foot)
side=tile('side',rim+[
'2415545545554142',
'3516877677876153',
'3516200000267153',
'2412hhi0hhi02142',
'3412iiisiiis2143',
'23110d100d101132',
'35170c166c167153',
'34160b156b166143',
'2515010551055152',
'3414455454454143']+foot)
bottom=tile('bottom', [
'1233343323334431','2455566555556452','2344434443444432','1222222222222221',
'3455554445555543','3444344444344443','2333334433333432','1222222222222221']*2)

preview=Image.new('RGBA',(448,448))
draw=ImageDraw.Draw(preview)
for image,ox,oy,dy,shade in [(front,32,126,6,.92),(side,224,222,-6,.75),(top,224,30,0,1)]:
    image=ImageEnhance.Brightness(image).enhance(shade)
    def project(i,j):
        return (ox+12*i,oy+dy*i+12*j) if dy else (ox+12*(i-j),oy+6*(i+j))
    for y in range(16):
        for x in range(16):
            draw.polygon([project(x,y),project(x+1,y),project(x+1,y+1),project(x,y+1)],fill=image.getpixel((x,y)))
preview.save(root/'preview.png')
