package io.candy.fableport;

import java.util.Arrays;

/** Screen-relative contacts from the game's own 720p HUD.
 *  A connected patch is one contact or group. Never infer a number of enemies.
 *  Positions are fractions of the visible radar radius, positive Y downward.
 */
final class RadarModel {
    static final int SIZE=128, LEFT=1060, TOP=548, COUNT=SIZE*SIZE;
    static final int ZOMBIE=1, CANDY=2, COIN=3, MAX=48;
    private static final int CX=63,CY=64,R=45;
    final float[] x=new float[MAX],y=new float[MAX];
    final int[] kind=new int[MAX],area=new int[MAX];
    int n;
    boolean visible;
    private final byte[] pixels=new byte[COUNT];
    private final int[] queue=new int[COUNT];
    private final int[] rim=new int[4];

    // The native mailbox contains all three sections from one completed present.
    // Only sampled pixels are shown. There is no estimate of HP, capacity or fill.
    static final int LIFE_X=152,LIFE_Y=40,LIFE_W=320,LIFE_H=80,LIFE_AT=COUNT;
    static final int METER_X=72,METER_Y=536,METER_W=208,METER_H=124,METER_AT=LIFE_AT+LIFE_W*LIFE_H;
    static final int PACKED_COUNT=METER_AT+METER_W*METER_H;
    static final int STRIP_W=280,STRIP_H=56,DIAL_W=180,DIAL_H=104;
    static final int STRIP_X=176,STRIP_Y=58,DIAL_X=88,DIAL_Y=548;
    private static final byte[] STRIP_MASK=new byte[STRIP_W*STRIP_H];
    private static final byte[] DIAL_MASK=new byte[DIAL_W*DIAL_H];
    static {
        // Contour of the original strip in logical coordinates, including
        // the angled stems. Discard the scene and the name below the strip.
        int[][] anchors={{194,81,216,103},{210,75,230,101},{230,79,254,101},
            {251,79,273,101},{271,79,294,101},{293,82,316,105},{312,83,336,104},
            {332,79,350,104},{352,81,373,105},{374,84,398,105},{394,79,415,105},
            {413,86,436,107},{435,80,446,109}};
        for(int[] k:anchors){
            int x=k[0],y=k[1],ux=k[2]-x,uy=k[3]-y;
            for(int j=STRIP_Y;j<STRIP_Y+STRIP_H;j++)for(int i=x-16;i<=x+26&&i<STRIP_X+STRIP_W;i++){
                float dx=i+.5f-x,dy=j+.5f-y;
                float t=Math.max(0,Math.min(1,(dx*ux+dy*uy)/(ux*ux+uy*uy)));
                float a=dx-t*ux,b=dy-t*uy;
                if((dx*dx+dy*dy<=225||a*a+b*b<=15)&&(i>=277||j<104))
                    STRIP_MASK[(j-STRIP_Y)*STRIP_W+i-STRIP_X]=1;
            }
        }
        for(int j=0;j<DIAL_H;j++)for(int i=0;i<DIAL_W;i++){
            float x=Math.abs(i+.5f+DIAL_X-178),y=j+.5f+DIAL_Y-636;
            float u=Math.max(0,x-75);
            if(y<0?x*x+y*y<=86*86:u*u+y*y<=121)DIAL_MASK[j*DIAL_W+i]=1;
        }
    }
    final int[] strip=new int[STRIP_W*STRIP_H],dial=new int[DIAL_W*DIAL_H];
    boolean showStrip,showDial;
    int revision;

    private boolean cutouts(int[] frame,boolean health){
        int edge=0,paint=0;
        boolean stripChanged=false,dialChanged=false;
        for(int j=0;health&&j<STRIP_H;j++){
            int src=LIFE_AT+(j+STRIP_Y-LIFE_Y)*LIFE_W+STRIP_X-LIFE_X;
            for(int i=0;i<STRIP_W;i++){
                int at=j*STRIP_W+i;
                if(STRIP_MASK[at]==0)continue;
                int v=frame[src+i],r=v>>>16&255,g=v>>>8&255,b=v&255;
                if(r+g+b<155)++edge;
                if((g>b+32&&g>=73&&r>=40)||(r>50&&r>g+36&&g<74&&b<75))++paint;
                int color=0xff000000|v;
                stripChanged|=strip[at]!=color;
                strip[at]=color;
            }
        }
        boolean stripVisible=edge>=200&&paint>=560;
        int warm=0,dark=0;
        for(int j=0;j<DIAL_H;j++){
            int src=METER_AT+(j+DIAL_Y-METER_Y)*METER_W+DIAL_X-METER_X;
            for(int i=0;i<DIAL_W;i++){
                int at=j*DIAL_W+i;
                if(DIAL_MASK[at]==0)continue;
                int v=frame[src+i],r=v>>>16&255,g=v>>>8&255,b=v&255;
                if(amber(r,g,b))++warm;
                if(r+g+b<132)++dark;
                int color=0xff000000|v;
                dialChanged|=dial[at]!=color;
                dial[at]=color;
            }
        }
        boolean dialVisible=warm>=690&&dark>=180;
        boolean changed=stripVisible!=showStrip||dialVisible!=showDial
                ||(stripVisible&&stripChanged)||(dialVisible&&dialChanged);
        showStrip=stripVisible;
        showDial=dialVisible;
        if(changed)++revision;
        return changed;
    }
    void clear(){visible=false;showStrip=false;showDial=false;n=0;}

    private static boolean amber(int r,int g,int b){
        return r>=100&&g>=49&&g*100<r*95&&b*5<g*4&&r>b+60;
    }
    private static byte classify(int r,int g,int b){
        // Disjoint chroma classes. The orange player arrow and outer frame
        // are excluded geometrically from pickup recognition below.
        if(r>=146&&10*r>17*g+450&&4*r>5*b+140&&g<85&&b<105)return ZOMBIE;
        if(r>=178&&b>=128&&g<124&&r>g+70&&b>g+56)return CANDY;
        if(r>=184&&g>=135&&g<r+8&&b<96&&g>b+75&&r>b+105)return COIN;
        return 0;
    }
    void scan(int[] frame){
        scan(frame,true);
    }
    // A new mailbox serial does not necessarily mean anything on screen moved.
    boolean scan(int[] frame,boolean health){
        boolean wasVisible=visible;
        if(frame==null||(frame.length!=COUNT&&frame.length!=PACKED_COUNT)){
            clear();
            return wasVisible;
        }
        Arrays.fill(pixels,(byte)0); Arrays.fill(rim,0);
        int grid=0, amberCount=0;
        for(int yy=-55;yy<=55;yy++)for(int xx=-55;xx<=55;xx++){
            int d=xx*xx+yy*yy;
            if(d>3025)continue;
            int at=(yy+CY)*SIZE+xx+CX;
            int color=frame[at],r=color>>>16&255,g=color>>>8&255,b=color&255;
            if(d>=2116){
                if(amber(r,g,b)){
                    ++rim[(xx>=0?1:0)|(yy>=0?2:0)];
                    ++amberCount;
                }
            }else if(d<=R*R){
                if(4*g>=3*r&&g>b+8&&r+g+b<360)++grid;
                byte type=classify(r,g,b);
                if(type==ZOMBIE || (d>=81 && d<=1764))pixels[at]=type;
            }
        }
        // Require the game's circular border AND green interior. Menus,
        // loading screens, movies and the road alone are not a radar.
        boolean valid=amberCount>=260&&grid>=2450;
        for(int v:rim)if(v<32)valid=false;
        if(!valid){
            clear();
            return wasVisible;
        }
        boolean changed=!wasVisible;
        visible=true;
        if(frame.length==PACKED_COUNT){
            changed|=cutouts(frame,health);
        }else{
            changed|=showStrip||showDial;
            showStrip=showDial=false;
        }
        int previous=n;
        n=0;
        for(int yy=CY-R;yy<=CY+R;yy++)for(int xx=CX-R;xx<=CX+R;xx++){
            int start=yy*SIZE+xx, type=pixels[start];
            if(type==0)continue;
            int head=0,tail=1,sumX=0,sumY=0,loX=xx,hiX=xx,loY=yy,hiY=yy;
            pixels[start]=0;queue[0]=start;
            while(head<tail){
                int p=queue[head++],u=p%SIZE,v=p/SIZE;
                sumX+=u;sumY+=v;
                loX=Math.min(loX,u);hiX=Math.max(hiX,u);
                loY=Math.min(loY,v);hiY=Math.max(hiY,v);
                for(int dy=-1;dy<=1;dy++)for(int dx=-1;dx<=1;dx++){
                    int q=p+dy*SIZE+dx;
                    if(pixels[q]==type){pixels[q]=0;queue[tail++]=q;}
                }
            }
            if(tail<(type==ZOMBIE?4:7)||tail>1100||hiX-loX<1||hiY-loY<1)continue;
            if(type!=ZOMBIE&&(tail>90||hiX-loX>12||hiY-loY>12))continue;
            if(n>=MAX)continue;
            float sx=(sumX/(float)tail-CX)/R;
            float sy=(sumY/(float)tail-CY)/R;
            changed|=kind[n]!=type||x[n]!=sx||y[n]!=sy||(area[n]>56)!=(tail>56);
            x[n]=sx;
            y[n]=sy;
            kind[n]=type;area[n]=tail;n++;
        }
        return changed||n!=previous;
    }
}
