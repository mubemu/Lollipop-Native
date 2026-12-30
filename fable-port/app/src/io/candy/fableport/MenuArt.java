package io.candy.fableport;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Typeface;
import static io.candy.fableport.Brand.*;

/** Shared drawing for the launcher and its controller prompts. */
final class MenuArt {
    final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.SUBPIXEL_TEXT_FLAG);
    final Typeface display,body;
    private final Path path=new Path();
    static final int PANEL=0xff211e25, CANVAS=0xfffcfaf9, LABEL=0xff29242d, MUTED=0xffc6bec9;
    static final int ACCENT=0xffff80aa, SELECTION=0xffffe5ee, EMPHASIS=0xffa1134e;

    MenuArt(Context c){
        display=Brand.display(c);body=Brand.body(c);
        p.setStrokeJoin(Paint.Join.ROUND);
        p.setStrokeCap(Paint.Cap.ROUND);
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
    void section(Canvas c){
        c.drawRect(-2048,-1024,486,1536,fill(PANEL));
        text(c,"Lollipop Native",body,26,56,76,360,0xffeee9ef);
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
