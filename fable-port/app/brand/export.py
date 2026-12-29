"""Compile original vector plates and outlined lettering to Android and standalone artwork.

Install fonttools and resvg-py to regenerate the publication assets. No downloaded artwork.
"""
import json
from pathlib import Path
from fontTools.ttLib import TTFont
from fontTools.pens.svgPathPen import SVGPathPen
from fontTools.pens.transformPen import TransformPen
from resvg_py import svg_to_bytes

HERE=Path(__file__).resolve().parent
APP=HERE.parent
RES=APP/"res"
OUT=HERE/"art"
OUT.mkdir(exist_ok=True)
art=json.loads((HERE/"candy.json").read_text(encoding="utf8"))
INK,PAPER,PINK,YELLOW="#201620","#FFF3DA","#FF3976","#FFCF35"
xmlns='xmlns:android="http://schemas.android.com/apk/res/android"'

def write(path,body):
    path.parent.mkdir(parents=True,exist_ok=True)
    path.write_text(body.rstrip()+"\n",encoding="utf8",newline="\n")

def vector(file,shapes,offset=0,scale=1):
    items='\n'.join('        <path android:fillColor="'+color+'" android:fillType="evenOdd" android:pathData="'+path+'" />' for color,path in shapes)
    write(RES/"drawable"/(file+".xml"),f'''<vector {xmlns}
    android:width="108dp" android:height="108dp"
    android:viewportWidth="108" android:viewportHeight="108">
    <group android:scaleX="{scale}" android:scaleY="{scale}"
        android:translateX="{offset}" android:translateY="{offset}">
{items}
    </group>
</vector>''')

bg=[(YELLOW,"M0 0H108V108H0Z"),("#FFAF36","M0 81L108 46V108H0Z")]
mono=[(INK,art[0][1]),(INK,art[3][1]+" "+art[6][1]),(INK,art[9][1])]
vector("candy_back",bg)
vector("candy_front",art,26.4,.46)
vector("candy_ink",mono,26.4,.46)
vector("icon",art,5.4,.81)
for api in [26,33]:
    themed='\n    <monochrome android:drawable="@drawable/candy_ink" />' if api==33 else ""
    write(RES/f"mipmap-anydpi-v{api}/ic_launcher.xml",f'''<adaptive-icon {xmlns}>
    <background android:drawable="@drawable/candy_back" />
    <foreground android:drawable="@drawable/candy_front" />{themed}
</adaptive-icon>''')
write(RES/"values/theme.xml",'''<resources>
    <style name="Lollipop" parent="@android:style/Theme.Material.NoActionBar.Fullscreen">
        <item name="android:windowBackground">#201620</item>
        <item name="android:colorAccent">#FF3976</item>
        <item name="android:windowSplashScreenBackground">#201620</item>
        <item name="android:windowSplashScreenAnimatedIcon">@mipmap/ic_launcher</item>
        <item name="android:windowSplashScreenAnimationDuration">155</item>
        <item name="android:windowLayoutInDisplayCutoutMode">shortEdges</item>
    </style>
</resources>''')

def paths(items):
    return "\n".join(f'<path fill="{color}" fill-rule="evenodd" d="{shape}"/>' for color,shape in items)

def master(name,w,h,body,width):
    svg=f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 {w} {h}" width="{w}" height="{h}" role="img"><title>Lollipop Native</title>\n{body}\n</svg>'
    write(OUT/(name+".svg"),svg)
    (OUT/(name+".png")).write_bytes(svg_to_bytes(svg_string=svg,width=width))
    return body

symbol=master("compact-symbol",120,120,paths(art),2048)
master("monochrome",120,120,paths(mono),1024)
square=paths(bg)+f'<g transform="translate(12 12) scale(.70)">{symbol}</g>'
master("icon-master",108,108,square,2048)
font=TTFont(APP/"assets/type/BarlowCondensed-BlackItalic.ttf")
glyphs=font.getGlyphSet()
def word(text,x,y,width):
    names=[font.getBestCmap()[ord(c)] for c in text]
    pen=SVGPathPen(glyphs)
    units=sum(glyphs[n].width for n in names)
    s=width/units
    for g in names:
        glyphs[g].draw(TransformPen(pen,(s,0,0,-s,x,y)))
        x+=s*glyphs[g].width
    return pen.getCommands()

def letters(parts):
    vectors=[]
    for stroke,weight,offset in [(INK,28,9),(PAPER,27,0),(INK,17,6),(INK,16,0),(None,0,0)]:
        for d,color in parts:
            style=f'stroke="{stroke}" stroke-width="{weight}" stroke-linejoin="round"' if stroke else ""
            vectors.append(f'<path transform="translate(0 {offset})" fill="{color}" {style} d="{d}"/>')
    return "\n".join(vectors)
horizontal=letters([(word("LOLLIPOP",27,130,490),PAPER),(word("NATIVE",543,130,388),YELLOW)])
master("horizontal-wordmark",960,162,horizontal,3200)
stacked=letters([(word("LOLLIPOP",31,323,498),PAPER),(word("NATIVE",72,431,395),YELLOW)])
locked=f'<g transform="rotate(-8 275 265)"><g transform="translate(125 0) scale(2.62)">{symbol}</g>{stacked}</g>'
master("transparent-logo",565,501,locked,3000)
master("github-logo",1150,220,f'<g transform="translate(14 10) scale(1.65)">{symbol}</g><g transform="translate(187 28)">{horizontal}</g>',2900)
master("bottom-screen",548,120,f'{symbol}<g transform="translate(111 22) scale(.45)">{horizontal}</g>',2048)
master("splash",1280,720,f'<rect width="1280" height="720" fill="{INK}"/><circle cx="640" cy="360" r="125" fill="{YELLOW}"/><g transform="translate(526 246) scale(1.9)">{symbol}</g>',1920)
definitions='<defs><clipPath id="round"><circle cx="54" cy="54" r="36"/></clipPath><clipPath id="soft"><rect x="18" y="18" width="72" height="72" rx="16"/></clipPath></defs>'
masks=[]
for i,(shape,plate) in enumerate([("round",symbol),("soft",symbol),("round",paths(mono))]):
    panel=paths(bg) if i!=2 else f'<rect width="108" height="108" fill="{PAPER}"/>'
    masks.append(f'<g transform="translate({92*i} 0)" clip-path="url(#{shape})">{panel}<g transform="translate(26.4 26.4) scale(.46)">{plate}</g></g>')
master("mask-review",292,108,definitions+f'<rect width="292" height="108" fill="{INK}"/>'+"".join(masks),876)
