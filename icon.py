"""Build the native application icon from the Stillkey mark."""
from PIL import Image, ImageDraw

im = Image.new("RGBA", (256, 256))
d = ImageDraw.Draw(im)
d.rounded_rectangle((0, 0, 255, 255), 66, "#83e6c1")
d.rounded_rectangle((78, 45, 178, 169), 50, outline="#103e39", width=18)
d.rounded_rectangle((55, 108, 201, 210), 25, "#103e39")
d.rounded_rectangle((119, 134, 137, 184), 9, "#83e6c1")
im.save("Stillkey.ico", sizes=[(i, i) for i in [16, 24, 32, 48, 64, 128, 256]])
