package com.ishar.kuma;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.drawable.Drawable;

/** Small own-drawn UI glyphs, not copied player artwork. */
public final class ControlIcon extends Drawable {
    private final String kind;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    public ControlIcon(String kind, int color) { this.kind = kind; p.setColor(color); }
    @Override public void draw(Canvas canvas) {
        canvas.save(); canvas.translate(getBounds().left, getBounds().top);
        canvas.scale(getBounds().width()/24f, getBounds().height()/24f);
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(1.8f); p.setStrokeCap(Paint.Cap.ROUND); p.setStrokeJoin(Paint.Join.ROUND);
        Path path = new Path();
        switch (kind) {
            case "play": p.setStyle(Paint.Style.FILL); path.moveTo(8,4);path.lineTo(20,12);path.lineTo(8,20);path.close();canvas.drawPath(path,p); break;
            case "pause": p.setStyle(Paint.Style.FILL);canvas.drawRoundRect(6,4,10,20,1,1,p);canvas.drawRoundRect(14,4,18,20,1,1,p);break;
            case "subtitles": canvas.drawRoundRect(2,4,22,20,3,3,p);canvas.drawLine(6,10,10,10,p);canvas.drawLine(14,10,18,10,p);canvas.drawLine(6,15,18,15,p);break;
            case "rotate": canvas.drawRoundRect(7,3,17,21,2,2,p);canvas.drawArc(1,5,23,19,195,75,false,p);canvas.drawLine(1,9,1,14,p);canvas.drawLine(1,14,5,13,p);break;
            case "fit": canvas.drawRoundRect(2,5,22,19,2,2,p);canvas.drawLine(8,9,5,12,p);canvas.drawLine(5,12,8,15,p);canvas.drawLine(16,9,19,12,p);canvas.drawLine(19,12,16,15,p);break;
            case "settings": canvas.drawCircle(12,12,4,p); for(int i=0;i<8;i++){ double a=i*Math.PI/4; canvas.drawLine(12+(float)Math.cos(a)*6,12+(float)Math.sin(a)*6,12+(float)Math.cos(a)*9,12+(float)Math.sin(a)*9,p); } break;
            case "search": canvas.drawCircle(10,10,6,p);canvas.drawLine(14.5f,14.5f,21,21,p);break;
            case "close": canvas.drawLine(6,6,18,18,p);canvas.drawLine(18,6,6,18,p);break;
            case "list": canvas.drawLine(3,5,21,5,p);canvas.drawLine(3,12,21,12,p);canvas.drawLine(3,19,21,19,p);break;
            case "grid": for(int x=3;x<=13;x+=10)for(int y=3;y<=13;y+=10)canvas.drawRoundRect(x,y,x+7,y+7,1,1,p);break;
            case "filter": path.moveTo(3,5);path.lineTo(21,5);path.lineTo(15,12);path.lineTo(15,19);path.lineTo(10,16);path.lineTo(10,12);path.close();canvas.drawPath(path,p);break;
            case "sort": canvas.drawLine(5,6,19,6,p);canvas.drawLine(5,12,15,12,p);canvas.drawLine(5,18,11,18,p);break;
            case "folder": canvas.drawRoundRect(2,6,22,19,2,2,p);canvas.drawLine(3,7,9,7,p);canvas.drawLine(9,7,11,9,p);canvas.drawLine(11,9,21,9,p);break;
            case "plus": canvas.drawLine(12,5,12,19,p);canvas.drawLine(5,12,19,12,p);break;
            case "rename": path.moveTo(4,16);path.lineTo(16,4);path.lineTo(20,8);path.lineTo(8,20);path.lineTo(3,21);path.close();canvas.drawPath(path,p);canvas.drawLine(13,7,17,11,p);break;
            case "info": canvas.drawCircle(12,12,9,p);canvas.drawLine(12,10,12,17,p);canvas.drawPoint(12,6.5f,p);break;
            case "delete": canvas.drawLine(4,6,20,6,p);canvas.drawLine(9,3,15,3,p);canvas.drawLine(6,6,7,21,p);canvas.drawLine(7,21,17,21,p);canvas.drawLine(17,21,18,6,p);canvas.drawLine(10,10,10,17,p);canvas.drawLine(14,10,14,17,p);break;
            case "move": canvas.drawRoundRect(2,7,22,21,2,2,p);canvas.drawLine(3,7,9,7,p);canvas.drawLine(9,7,11,10,p);canvas.drawLine(6,15,17,15,p);canvas.drawLine(14,12,17,15,p);canvas.drawLine(17,15,14,18,p);break;
            case "lock": canvas.drawRoundRect(5,10,19,22,2,2,p);canvas.drawArc(8,2,16,16,180,180,false,p);canvas.drawLine(12,15,12,18,p);break;
            case "unlock": canvas.drawRoundRect(5,10,19,22,2,2,p);canvas.drawArc(8,2,16,16,180,150,false,p);canvas.drawLine(12,15,12,18,p);break;
            case "speed": canvas.drawArc(3,5,21,21,150,240,false,p);canvas.drawLine(12,13,16.5f,7.5f,p);canvas.drawCircle(12,13,1.4f,p);break;
            case "audio": path.moveTo(4,9);path.lineTo(8,9);path.lineTo(13,4.5f);path.lineTo(13,19.5f);path.lineTo(8,15);path.lineTo(4,15);path.close();canvas.drawPath(path,p);canvas.drawArc(14.5f,8.5f,20.5f,15.5f,-50,100,false,p);canvas.drawArc(16.5f,6,23,18,-50,100,false,p);break;
            case "shader": path.moveTo(12,3);path.lineTo(13.8f,9.2f);path.lineTo(20,11);path.lineTo(13.8f,12.8f);path.lineTo(12,19);path.lineTo(10.2f,12.8f);path.lineTo(4,11);path.lineTo(10.2f,9.2f);path.close();canvas.drawPath(path,p);canvas.drawLine(18.5f,16.5f,19.5f,20.5f,p);break;
            case "check": canvas.drawLine(4,12,9,17,p);canvas.drawLine(9,17,20,6,p);break;
            case "more": p.setStyle(Paint.Style.FILL);canvas.drawCircle(12,5,1.7f,p);canvas.drawCircle(12,12,1.7f,p);canvas.drawCircle(12,19,1.7f,p);break;
            case "back": canvas.drawLine(19,12,4,12,p);canvas.drawLine(4,12,11,5,p);canvas.drawLine(4,12,11,19,p);break;
            case "previous":
                canvas.drawLine(6,4,6,20,p);path.moveTo(19,5);path.lineTo(9,12);path.lineTo(19,19);path.close();canvas.drawPath(path,p);break;
            case "next":
                canvas.drawLine(18,4,18,20,p);path.moveTo(5,5);path.lineTo(15,12);path.lineTo(5,19);path.close();canvas.drawPath(path,p);break;
            case "rewind": case "forward":
                canvas.save();if (kind.equals("forward")) {canvas.translate(24,0);canvas.scale(-1,1);}
                path.moveTo(12,5);path.lineTo(4,12);path.lineTo(12,19);path.close();canvas.drawPath(path,p);
                path.reset();path.moveTo(21,5);path.lineTo(13,12);path.lineTo(21,19);path.close();canvas.drawPath(path,p);canvas.restore();break;
            case "rewind300": drawCurvedLabel(canvas, "300", false);break;
            case "rewind10": drawCurvedLabel(canvas, "10", false);break;
            case "forward10": drawCurvedLabel(canvas, "10", true);break;
            case "forward300": drawCurvedLabel(canvas, "300", true);break;
            case "controlsShow":
                canvas.drawOval(3,7,21,17,p);canvas.drawCircle(12,12,3,p);break;
            case "controlsHide":
                canvas.drawOval(3,7,21,17,p);canvas.drawCircle(12,12,3,p);canvas.drawLine(4,4,20,20,p);break;
            default: canvas.drawCircle(12,12,8,p);
        }
        canvas.restore();
    }
    private void drawCurvedLabel(Canvas canvas, String label, boolean forward) {
        canvas.save();
        if (forward) { canvas.translate(24, 0); canvas.scale(-1, 1); }
        Paint.Style oldStyle = p.getStyle();
        float oldTextSize = p.getTextSize();
        Paint.Align oldAlign = p.getTextAlign();
        android.graphics.Typeface oldTypeface = p.getTypeface();
        canvas.drawArc(4, 4, 20, 20, 35, 220, false, p);
        Path arrow = new Path();
        arrow.moveTo(4.8f, 8.3f); arrow.lineTo(9.1f, 7.8f); arrow.lineTo(7.2f, 11.4f); arrow.close();
        p.setStyle(Paint.Style.FILL); canvas.drawPath(arrow, p);
        p.setStyle(Paint.Style.FILL);
        p.setTextAlign(Paint.Align.CENTER);
        p.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        p.setTextSize(label.length() == 3 ? 5.7f : 7.2f);
        canvas.drawText(label, 12, 14.4f, p);
        p.setTypeface(oldTypeface); p.setTextAlign(oldAlign); p.setTextSize(oldTextSize); p.setStyle(oldStyle);
        canvas.restore();
    }
    @Override public int getIntrinsicWidth() { return Math.round(24*android.content.res.Resources.getSystem().getDisplayMetrics().density); }
    @Override public int getIntrinsicHeight() { return getIntrinsicWidth(); }
    @Override public void setAlpha(int alpha) { p.setAlpha(alpha); invalidateSelf(); }
    @Override public void setColorFilter(ColorFilter filter) { p.setColorFilter(filter); }
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}
