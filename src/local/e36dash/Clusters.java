package local.e36dash;

import android.content.Context;
import android.graphics.*;
import java.util.Locale;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;

/** Shared 840 × 320 instrument canvas. Only the pointers interpolate, numbers stay live. */
final class Clusters {
    static final int FIRST = 6, RACING = 7;
    static final String[] NAMES = {"Спорт", "Классика", "Ночь", "OEM+", "Ралли", "Телеметрия",
        "eDash Classic", "eDash Racing", "BMW Live Cockpit", "BMW Live · график",
        "BMW M Track", "BMW M Sport", "Audi RS Performance", "Audi Virtual Cockpit"};
    private static final int WHITE=0xfff6faff, GREY=0xffa3b3c9, RED=0xffff3645,
            LIME=0xffa2f749, GOLD=0xffffdf42, BLUE=0xff46cfff, DARK=0xff253043;
    private static final Typeface SPORT=Typeface.create("sans-serif-condensed",Typeface.BOLD_ITALIC);
    private static final Typeface SQUARE=Typeface.create("sans-serif-medium",Typeface.NORMAL);
    private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Path path=new Path();
    private final RectF rect=new RectF();
    private final Rect source=new Rect();
    private final PathMeasure measure=new PathMeasure();
    private final float[] pos=new float[2], tangent=new float[2];
    private final Shader glow=new RadialGradient(0,0,1,0xff1056bf,0x00003090,Shader.TileMode.CLAMP);
    private final Bitmap cars;
    private final float[] revs=new float[80], sensor=new float[80];
    private int head, previousSession, theme;
    private boolean previousDemo, previousRatio;
    private long sampled, frame;
    private float rpm, speed;
    private String revLabel, velocity, unit;
    private final String[] names={"ОЖ","","",""}, values=new String[4];
    private static final DateTimeFormatter CLOCK=DateTimeFormatter.ofPattern("HH:mm");
    private static final DateTimeFormatter DATE=DateTimeFormatter.ofPattern("EEEE · dd.MM.yyyy",new Locale("ru"));

    Clusters(Context context) {
        int id=context.getResources().getIdentifier("e36_views","drawable",context.getPackageName());
        cars=BitmapFactory.decodeResource(context.getResources(),id);
        p.setTextAlign(Paint.Align.CENTER);
    }

    private static float clamp(double v) { return (float)Math.min(1,Math.max(0,v)); }
    private static String format(double v,String pattern) {
        return Double.isNaN(v) ? "—" : String.format(Locale.FRANCE,pattern,v);
    }

    boolean draw(Canvas canvas,int skin,long now,int session,boolean demo,boolean obd,boolean ratio,
                 String status,int reading,String kmh,String units,double water,double extra,double control,double aux,double g) {
        theme=skin;
        revLabel=reading<0?"—":Integer.toString(reading);
        velocity=kmh;
        unit=units;
        float target=Math.max(0,reading);
        float road=kmh.equals("—")?0:Float.parseFloat(kmh);
        boolean reset=frame==0 || now-frame>1000 || previousSession!=session ||
                previousDemo!=demo || previousRatio!=ratio;
        if(reset) {
            java.util.Arrays.fill(revs,Float.NaN);
            java.util.Arrays.fill(sensor,Float.NaN);
            sampled=now-125;
        }
        float blend=reset?1:1-(float)Math.exp(-(now-frame)/48.0);
        rpm=reading<0 || Math.abs(target-rpm)<3?target:rpm+(target-rpm)*blend;
        speed=kmh.equals("—") || Math.abs(road-speed)<.1?road:speed+(road-speed)*blend;
        frame=now;
        previousSession=session;
        previousDemo=demo;
        previousRatio=ratio;
        if(now-sampled>=125) {
            sampled=now;
            revs[head]=reading<0?Float.NaN:clamp(reading/8000f);
            sensor[head]=ratio?clamp((extra+20)/120):clamp(extra/1.3);
            head=(head+1)%revs.length;
        }
        names[1]=ratio?"Воздух":"Лямбда";
        names[2]=ratio?"Зажигание":"Дроссель";
        names[3]=obd?"Топливо":ratio?"Нагрузка":"Сеть";
        values[0]=format(water,"%.0f °C");
        values[1]=format(extra,ratio?"%.0f °C":"%.2f В");
        values[2]=format(control,ratio?"%.1f°":"%.0f %%");
        values[3]=format(aux,obd?"%.0f %%":ratio?"%.2f мс":"%.1f В");
        int accent=skin<8?LIME:skin<12?BLUE:WHITE;
        text(canvas,(demo?"ДЕМО":"АВТО")+"   /   "+(obd?"OBD2":"E36"),94,19,14,accent);
        text(canvas,status,420,19,13,GREY,435);
        text(canvas,NAMES[skin],737,19,14,WHITE);
        line(canvas,18,28,822,28,1,DARK);
        switch(skin) {
            case 6: classic(canvas,g); break;
            case 7: racing(canvas); break;
            case 8: case 9: cockpit(canvas); break;
            case 10: track(canvas); break;
            case 11: sport(canvas); break;
            case 12: case 13: audi(canvas,water,aux,obd,ratio); break;
        }
        line(canvas,18,252,822,252,skin<8?3:1,skin<8?GOLD:GREY);
        for(int i=0;i<4;i++) {
            int x=105+210*i;
            text(canvas,names[i],x,271,14,GREY);
            text(canvas,values[i],x,308,34,WHITE);
            if(i>0) line(canvas,x-105,264,x-105,306,1,DARK);
        }
        return demo || rpm!=target || speed!=road;
    }

    private void text(Canvas c,String s,float x,float y,float size,int color) {
        text(c,s,x,y,size,color,840);
    }
    private void text(Canvas c,String s,float x,float y,float size,int color,int max) {
        p.setTypeface(theme<12 && size>=17?SPORT:SQUARE);
        p.setTextSize(size);
        p.setTextScaleX(theme>=8 && size>=30?1.12f:1);
        p.setColor(color);
        float width=p.measureText(s);
        if(width>max) p.setTextScaleX(p.getTextScaleX()*max/width);
        c.drawText(s,x,y,p);
    }
    private void line(Canvas c,float x,float y,float X,float Y,float w,int color) {
        p.setStrokeWidth(w);
        p.setColor(color);
        c.drawLine(x,y,X,Y,p);
    }
    private void dot(Canvas c,float x,float y,float radius,int color) {
        p.setColor(color);
        c.drawCircle(x,y,radius,p);
    }
    private void stroke(Canvas c,float width,int color) {
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(width);
        p.setColor(color);
        c.drawPath(path,p);
        p.setStyle(Paint.Style.FILL);
    }
    private void halo(Canvas c,float x,float y,float w,float h) {
        c.save();
        c.translate(x,y);
        c.scale(w,h);
        p.setShader(glow);
        dot(c,0,0,1,WHITE);
        p.setShader(null);
        c.restore();
    }
    private void car(Canvas c,int view,float x,float y,float size) {
        int half=cars.getWidth()/2;
        int left=view%2*half, top=view/2*half;
        source.set(left,top,left+half,top+half);
        rect.set(x-size/2,y-size/2,x+size/2,y+size/2);
        c.drawBitmap(cars,source,rect,p);
    }
    private void number(Canvas c,int x,int y,int size,boolean rev,int width) {
        text(c,rev?revLabel:velocity,x,y,size,WHITE,width);
        text(c,rev?"об/мин":unit,x,y+23,16,GREY,width);
    }

    private void classic(Canvas c,double g) {
        for(int i=0;i<7;i++) {
            int color=i<3?LIME:i<5?GOLD:RED;
            boolean lit=rpm>=(i+1)*900;
            dot(c,321+i*33,44,10,lit?color&0x55ffffff:DARK);
            dot(c,321+i*33,44,6,lit?color:0xff111a22);
        }
        rect.set(259,74,581,396);
        path.rewind();
        path.addArc(rect,180,180);
        gauge(c,rpm/8000,8,1,30,LIME,0);
        number(c,420,199,92,false,220);
        rect.set(46,65,204,223);
        path.rewind();
        path.addArc(rect,140,260);
        gauge(c,clamp(g/2.5),5,1,5,GOLD,16);
        text(c,format(g,"%.2f g"),125,155,30,GOLD,103);
        text(c,"ОБОРОТЫ",717,109,17,GREY);
        text(c,revLabel,717,162,50,WHITE,180);
        line(c,640,185,793,185,2,GOLD);
    }

    private void racing(Canvas c) {
        path.rewind();
        path.moveTo(37,148);
        path.quadTo(130,61,267,61);
        path.lineTo(804,61);
        gauge(c,rpm/8000,8,1,39,LIME,0);
        number(c,184,190,69,false,194);
        line(c,573,93,803,93,4,GOLD);
        dot(c,420,167,79,GREY);
        dot(c,420,167,78,Color.BLACK);
        rect.set(349,96,491,238);
        path.rewind();
        path.addArc(rect,145,250);
        gauge(c,rpm/8000,4,2,2,WHITE,17);
        if(!revLabel.equals("—")) {
            double a=Math.toRadians(145+250*clamp(rpm/8000));
            line(c,420,167,420+64*(float)Math.cos(a),167+64*(float)Math.sin(a),4,RED);
            dot(c,420,167,6,RED);
        }
        text(c,revLabel,420,216,25,WHITE);
        text(c,"об/мин",420,232,11,GREY);
    }

    // Follow the same contour for scale marks, the filled portion and the red band.
    // Label offset is signed along the right normal of the path in screen coordinates.
    private void gauge(Canvas c,float fraction,int divisions,int step,float width,int color,int offset) {
        measure.setPath(path,false);
        float length=measure.getLength();
        boolean tach=divisions*step==8;
        boolean thick=width>=22;
        int n=divisions*(thick?12:6);
        stroke(c,width,theme==11?0xff641322:DARK);
        if(!thick) stroke(c,1,GREY);
        for(int i=0;i<n;i++) {
            float t=i/(float)n;
            measure.getPosTan(length*t,pos,tangent);
            float x=pos[0],y=pos[1];
            measure.getPosTan(length*(i+1)/n,pos,tangent);
            boolean hot=tach && t>=.8125f;
            int ink=hot?RED:color;
            if(t<fraction || hot) {
                if(!thick && t<fraction) line(c,x,y,pos[0],pos[1],width+7,ink&0x44ffffff);
                line(c,x,y,pos[0],pos[1],width,t<fraction?ink:0xffa01b2c);
            }

        }
        for(int i=0;i<=n;i++) {
            float t=i/(float)n;
            measure.getPosTan(length*t,pos,tangent);
            float x=pos[0],y=pos[1],dx=-tangent[1],dy=tangent[0];
            boolean major=i%(n/divisions)==0;
            float tick=thick?width*.5f:(major?8:4)*Math.signum(offset);
            float start=thick ? (major?.64f:-1)*tick : 0;
            line(c,x+dx*start,y+dy*start,x+dx*tick,y+dy*tick,
                    major?2:1,thick?0x55000000:WHITE);
            if(!major) continue;
            String label=theme==6 && !tach?format(i*2.5/n,"%.1f"):Integer.toString(i*step*divisions/n);
            text(c,label,x+dx*offset,y+dy*offset+5,
                    thick?17:14,thick && t<fraction && color!=RED?Color.BLACK:tach && t>.8125 && !thick?RED:WHITE);
        }
        if(fraction>0 && !thick) {
            measure.getPosTan(length*clamp(fraction),pos,tangent);
            dot(c,pos[0],pos[1],5,WHITE);
        }
    }

    private void chart(Canvas c,float[] history,int x,int y,int w,int h,int color) {
        for(int i=0;i<=6;i++) line(c,x+i*w/6f,y,x+i*w/6f,y+h,1,DARK);
        for(int i=0;i<=4;i++) line(c,x,y+i*h/4f,x+w,y+i*h/4f,1,DARK);
        path.rewind();
        boolean connected=false;
        for(int i=0;i<history.length;i++) {
            float v=history[(head+i)%history.length];
            if(Float.isNaN(v)) { connected=false; continue; }
            float X=x+i*w/(history.length-1f), Y=y+h*(1-v);
            if(connected) path.lineTo(X,Y);
            else path.moveTo(X,Y);
            connected=true;
            if(i==history.length-1) dot(c,X,Y,4,color);
        }
        stroke(c,2,color);
    }

    private void cockpit(Canvas c) {
        boolean live=theme==8;
        halo(c,420,239,350,68);
        for(int i=0;i<2;i++) {
            boolean left=i==0;
            float edge=left?38:802, inner=left?245:595;
            path.rewind();
            path.moveTo(inner,233);
            if(live) {
                path.cubicTo(edge,233,edge,192,edge,146);
                path.cubicTo(edge,71,edge,51,inner,48);
            } else {
                path.lineTo(left?101:739,233);
                path.lineTo(edge,158);
                path.lineTo(edge,126);
                path.lineTo(left?136:704,48);
                path.lineTo(inner,48);
            }
            gauge(c,left?speed/300:rpm/8000,left?6:8,left?50:1,live?6:3,
                    live?BLUE:WHITE,left?22:-22);
            number(c,left?203:637,160,left?68:59,!left,197);
        }
        if(live) {
            halo(c,420,214,129,24);
            car(c,0,420,146,185);
        } else {
            text(c,"ОБОРОТЫ  /  0–8000",420,83,13,GREY);
            chart(c,revs,326,96,188,100,BLUE);
        }
    }

    private void track(Canvas c) {
        halo(c,420,239,214,60);
        for(int side=-1;side<=1;side+=2) {
            path.rewind();
            path.moveTo(420+side*111,237);
            path.lineTo(420+side*158,150);
            path.lineTo(420+side*158,127);
            path.lineTo(420+side*111,43);
            gauge(c,rpm/8000,4,2,7,WHITE,-side*19);
        }
        number(c,420,169,74,true,222);
        number(c,125,155,56,false,193);
        text(c,names[0],715,112,17,GREY);
        text(c,values[0],715,164,45,WHITE,190);
    }

    private void stripe(Canvas c,int start,int width,int color) {
        path.rewind();
        path.moveTo(start,235);
        path.lineTo(start+115,46);
        path.lineTo(start+115+width,46);
        path.lineTo(start+width,235);
        path.close();
        p.setColor(color);
        c.drawPath(path,p);
    }

    private void sport(Canvas c) {
        stripe(c,45,551,0xff08142a);
        stripe(c,198,33,0xff0573ce);
        stripe(c,232,33,0xff24358a);
        stripe(c,266,33,0xffa02249);
        halo(c,417,226,194,61);
        stripe(c,63,227,0x98020a19);
        number(c,179,164,60,true,200);
        number(c,475,167,90,false,212);
        path.rewind();
        path.moveTo(623,235);
        path.lineTo(738,46);
        gauge(c,rpm/8000,8,1,42,RED,0);
        line(c,650,235,765,46,2,WHITE);
        line(c,678,44,767,44,2,RED);
    }

    private void sideGauge(Canvas c,boolean left,double value,int min,int max) {
        int x=left?26:814, sign=left?1:-1;
        float level=clamp((value-min)/(max-min));
        for(int i=0;i<20;i++) {
            float y=211-i*7;
            float X=x+sign*Math.abs(i-9.5f)*1.6f;
            line(c,X,y,X+sign*5,y,5,i<level*20?WHITE:DARK);
        }
        text(c,""+max,x+sign*22,64,14,left?RED:WHITE);
        text(c,""+min,x+sign*22,232,14,GREY);
        text(c,left?"°C":names[3],x+sign*41,149,14,GREY,65);
    }

    private void audi(Canvas c,double water,double aux,boolean obd,boolean ratio) {
        boolean rs=theme==12;
        sideGauge(c,true,water,50,130);
        sideGauge(c,false,aux,obd||ratio?0:10,obd?100:ratio?15:16);
        ZonedDateTime time=ZonedDateTime.now();
        int center=rs?178:420;
        text(c,"Дата и время",center,100,16,WHITE);
        line(c,center-77,109,center+77,109,1,GREY);
        text(c,CLOCK.format(time),center,151,36,WHITE);
        text(c,DATE.format(time),center,178,14,GREY,173);
        if(rs) {
            path.rewind();
            path.moveTo(284,226);
            path.lineTo(395,71);
            path.lineTo(580,71);
            gauge(c,rpm/8000,8,1,20,WHITE,-20);
            number(c,482,158,68,false,163);
            text(c,revLabel+" об/мин",482,218,23,WHITE,178);
            text(c,names[1],679,88,17,WHITE);
            chart(c,sensor,612,102,134,73,WHITE);
            text(c,values[1],679,209,24,WHITE,141);
        } else {
            car(c,1,205,101,108);
            car(c,2,635,100,162);
            for(int i=0;i<2;i++) {
                int x=i==0?205:635;
                path.rewind();
                path.moveTo(x-91,181);
                path.lineTo(x+91,181);
                gauge(c,i==0?rpm/8000:speed/240,i==0?8:4,i==0?1:60,10,WHITE,-14);
                text(c,i==0?revLabel+" об/мин":velocity,x,222,25,WHITE,196);
            }
            text(c,unit,635,242,12,GREY);
        }
    }
}
