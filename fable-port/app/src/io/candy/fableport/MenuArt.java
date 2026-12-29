package io.candy.fableport;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import static io.candy.fableport.Brand.*;

/** Printing plates for the landscape cover, section dividers and menu pictograms. */
final class MenuArt {
    final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.SUBPIXEL_TEXT_FLAG);
    final Typeface display,script,body;
    private final RectF box=new RectF();
    private final Path path=new Path(),dots=new Path(),fade=new Path();

    MenuArt(Context c){
        display=Brand.display(c);body=Brand.body(c);script=Brand.lettering(c);
        p.setStrokeJoin(Paint.Join.ROUND);
        p.setStrokeCap(Paint.Cap.ROUND);
        for(int row=0;row<66;row++){
            float y=row*11;
            for(float x=(row%2)*5.5f;x<700;x+=11){
                float factor=(float)Math.min(1,Math.max(0,Math.abs(y-300+x*.32f)/256-.17f));
                if(factor>.12f)dots.addCircle(x,y,3.85f*factor,Path.Direction.CW);
                if(y>420&&x<535)fade.addCircle(x,y,Math.min(3.9f,(y-420)*.015f),Path.Direction.CW);
            }
        }
    }
    Paint fill(int color){p.setStyle(Paint.Style.FILL);p.setColor(color);return p;}
    Paint line(int color,float width){
        p.setColor(color);p.setStrokeWidth(width);p.setStyle(Paint.Style.STROKE);return p;
    }
    void polygon(Canvas c,int color,float... xy){
        path.rewind();path.moveTo(xy[0],xy[1]);
        for(int i=2;i<xy.length;i+=2)path.lineTo(xy[i],xy[i+1]);
        path.close();c.drawPath(path,fill(color));
    }
    void text(Canvas c,String label,Typeface font,float size,float x,float y,float cap,int color){
        if(label==null||label.isEmpty())return;
        p.setTypeface(font);p.setTextSize(size);
        float width=p.measureText(label);
        if(width>cap)p.setTextSize(size*cap/width);
        c.drawText(label,x,y,fill(color));
    }
    void center(Canvas c,String s,Typeface font,float size,float x,float baseline,float cap,int color){
        p.setTypeface(font);p.setTextSize(size);
        float w=p.measureText(s);
        text(c,s,font,size,x-Math.min(w,cap)/2,baseline,cap,color);
    }
    void right(Canvas c,String s,Typeface font,float size,float x,float baseline,float cap,int color){
        p.setTypeface(font);p.setTextSize(size);
        text(c,s,font,size,x-Math.min(p.measureText(s),cap),baseline,cap,color);
    }
    void spark(Canvas c,float x,float y,float radius,float angle,int color){
        c.save();c.translate(x,y);c.rotate(angle);c.scale(radius,radius);
        polygon(c,INK,0,-1,.25f,-.25f,.88f,0,.24f,.24f,0,1,-.24f,.26f,-.88f,0,-.23f,-.25f);
        c.scale(.64f,.64f);
        polygon(c,color,0,-1,.25f,-.25f,.88f,0,.24f,.24f,0,1,-.24f,.26f,-.88f,0,-.23f,-.25f);
        c.restore();
    }
    void cover(Canvas c){
        // The raspberry plate bleeds off the edge. The ink keyline masks the screen join.
        polygon(c,INK,-600,-300,696,-300,540,720,-600,720);
        polygon(c,PINK,-600,-300,682,-300,526,720,-600,720);
        c.save();
        path.rewind();path.moveTo(-500,-250);path.lineTo(674,-250);path.lineTo(526,720);
        path.lineTo(-500,720);path.close();c.clipPath(path);
        for(int i=0;i<18;i++){
            c.save();c.rotate(20*i+3,302,317);
            polygon(c,0xffff6290,302,317,243,-350,402,-350);c.restore();
        }
        c.drawPath(dots,fill(0x6da40b39));
        polygon(c,YELLOW,-32,146,167,234,116,239,217,319,-36,243,39,234);
        polygon(c,YELLOW,461,263,541,172,528,205,663,114,612,211,534,241,552,216);
        c.restore();
        c.save();c.rotate(-10,296,220);
        box.set(130,34,464,451);
        Brand.symbol(c,box);c.restore();
        spark(c,123,150,38,-9,YELLOW);spark(c,155,101,17,8,PAPER);
        spark(c,481,94,34,10,PAPER);spark(c,498,144,15,7,YELLOW);
        c.save();c.rotate(-8,292,371);
        // Stacked lettering is outlined as a single die-cut sticker.
        p.setTypeface(script);
        for(int layer=0;layer<5;layer++){
            float shift=layer==0?13:layer==1?0:layer==2?8:0;
            for(int i=0;i<2;i++){
                String word=i==0?"LOLLIPOP":"NATIVE";
                p.setTextSize(150);
                p.setTextSize(150*(i==0?498f:395f)/p.measureText(word));
                if(layer==0)line(INK,31);
                if(layer==1)line(PAPER,31);
                if(layer==2)line(INK,20);
                if(layer==3)line(INK,17);
                if(layer==4)fill(i==0?PAPER:YELLOW);
                c.drawText(word,(i==0?42:83)+(layer==0?5:0),(i==0?370:479)+shift,p);
            }
        }
        c.restore();
        spark(c,495,449,35,8,YELLOW);spark(c,68,448,21,-8,PAPER);
    }
    void section(Canvas c){
        polygon(c,CHERRY,-600,-300,569,-300,435,720,-600,720);
        polygon(c,PINK,-600,-300,565,-300,430,720,-600,720);
        polygon(c,INK,-600,-300,547,-300,414,720,-600,720);
        c.drawPath(fade,fill(0x20ff3976));
        box.set(44,35,94,96);Brand.symbol(c,box);
        text(c,"LOLLIPOP NATIVE",script,30,104,75,295,PAPER);
        polygon(c,PINK,52,123,119,123,113,133,46,133);
        polygon(c,YELLOW,125,123,149,123,143,133,119,133);
    }
    void glyph(Canvas c,int id,float x,float y,float size,int color){
        c.save();c.translate(x,y);c.scale(size/32,size/32);
        line(color,2.8f);
        switch(id){
            case 0:polygon(c,color,-9,-14,14,0,-9,14);break;
            case 1:
                c.drawRoundRect(-14,-11,14,8,2,2,p);c.drawLine(0,9,0,13,p);c.drawLine(-7,13,7,13,p);
                c.drawLine(-7,0,-2,-5,p);break;
            case 2:
                c.drawRoundRect(-7,-13,14,4,2,2,p);
                c.drawLine(-14,-4,-14,11,p);c.drawLine(-13,11,5,11,p);break;
            case 3:
                path.rewind();path.moveTo(-13,-13);path.lineTo(7,-13);path.lineTo(13,-7);
                path.lineTo(13,13);path.lineTo(-13,13);path.close();c.drawPath(path,p);
                c.drawRect(-7,2,7,13,p);c.drawLine(-6,-7,2,-7,p);break;
            case 4:
                c.drawRect(-10,-10,10,10,p);c.drawRect(-4,-4,4,4,fill(color));
                line(color,2.5f);
                for(int i=0;i<4;i++){
                    for(int j=-6;j<=6;j+=6)c.drawLine(j,-11,j,-15,p);
                    c.rotate(90);
                }
                break;
            case 5:
                for(int i=-1;i<=1;i++){
                    float dot=i==0?6:-5;
                    c.drawLine(-13,i*10,dot-4,i*10,p);c.drawLine(dot+4,i*10,13,i*10,p);
                    c.drawCircle(dot,i*10,3.5f,p);
                }
                break;
            case 6:c.drawCircle(0,0,14,p);c.drawLine(0,-1,0,7,p);c.drawCircle(0,-7,1.9f,fill(color));break;
            case 7:
                c.drawLine(-12,-10,-12,12,p);c.drawLine(-12,12,10,12,p);
                c.drawLine(-12,-10,-3,-10,p);c.drawLine(10,12,10,4,p);
                c.drawLine(0,0,13,-13,p);c.drawLine(13,-13,13,-4,p);c.drawLine(13,-13,4,-13,p);break;
            case 8:c.drawLine(-11,0,-3,8,p);c.drawLine(-3,8,12,-8,p);break;
            case 9:c.drawLine(-4,-7,3,0,p);c.drawLine(3,0,-4,7,p);break;
            case 10:c.drawLine(4,-7,-3,0,p);c.drawLine(-3,0,4,7,p);break;
        }
        c.restore();
    }
}
