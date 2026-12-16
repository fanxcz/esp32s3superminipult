"""Export Blender renders and the 75% Paint atlas for each Native client."""
from pathlib import Path
from PIL import Image, ImageEnhance

root = Path(__file__).resolve().parents[1]
src = root / "dist/art"
pc = root / "companion/art"
android = root / "apk/res/drawable-nodpi"
web = root / "firmware/native/main"
for folder in (pc, android):
    folder.mkdir(exist_ok=True)

def resize(image, width):
    return image.resize((width, round(image.height*width/image.width)), Image.Resampling.LANCZOS)

board = Image.open(src/"board.png").convert("RGBA")
board = board.crop(board.getbbox())
board = ImageEnhance.Contrast(board).enhance(1.09)
board.save(root/"site/supermini.png", optimize=True)
resize(board, 220).save(pc/"board.png")
resize(board, 420).save(android/"supermini.png")
resize(board, 280).save(web/"board.webp", quality=86)
atlas = Image.open(src/"Pult-Paint.png").convert("RGBA")
assert atlas.size == (576,384) and not atlas.getpixel((0,0))[3]
atlas = ImageEnhance.Color(atlas).enhance(1.55)
resize(atlas, 216).save(web/"icons.webp", quality=92)
for i, name in enumerate(("pult","mouse","game","folder","upload","download")):
    x,y = i%3*192,i//3*192
    icon = atlas.crop((x,y,x+192,y+192))
    resize(icon,48 if not i else 28).save(pc/(name+".png"))
    resize(icon,96).save(android/("pult_"+name+".png"))
    if not i:
        icon.save(pc/"pult.ico",sizes=[(n,n) for n in (16,24,32,48,64,128)])
        resize(icon,96).save(root/"site/pult.png")
        launcher=Image.new("RGBA",(256,256))
        launcher.paste(icon,(32,32))
        launcher.save(android/"pult_launcher.png")
