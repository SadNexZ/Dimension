package dimension;

import arc.Core;
import arc.graphics.Color;
import arc.graphics.g2d.*;
import arc.math.Mathf;
import arc.math.geom.*;
import arc.math.geom.Geometry;
import arc.util.Align;
import mindustry.ui.Fonts;

/** Tile-aligned UI drawn after the world, in the same coordinates as the HUD. */
final class PlanGuides {
    private static final Color red=Color.valueOf("ff6065"),shadow=Color.valueOf("211521"),
        cream=Color.valueOf("ffdc86"),white=Color.valueOf("fff6ed"),
        heal=Color.valueOf("84f491"),shield=Color.valueOf("79e6ff"),boost=Color.valueOf("feb380");
    static Color healColor(){return heal;}
    static Color shieldColor(){return shield;}
    static Color boostColor(){return boost;}
    static Color accentColor(){return cream;}
    private static final float FLOOR=.035f;
    private final Dimension.View view;
    private final Vec3[] a=new Vec3[12],b=new Vec3[12];
    private final Vec3 from=new Vec3(),to=new Vec3();
    private final GlyphLayout layout=new GlyphLayout();
    private final Color ink=new Color();
    private final StringBuilder text=new StringBuilder();
    private int count;
    PlanGuides(Dimension.View view){
        this.view=view;
        for(int i=0;i<a.length;i++){a[i]=new Vec3();b[i]=new Vec3();}
    }
    private void project(Vec3 p){
        view.cam.project(p,0,0,view.getWidth(),view.getHeight());
        p.x+=view.x;p.y+=view.y;
    }
    private boolean point(Vec3 p,float x,float y){
        return point(p,x,y,FLOOR);
    }
    private boolean point(Vec3 p,float x,float y,float height){
        p.set(x,height,-y);
        if(!view.cam.frustum.containsPoint(p))return false;
        project(p);
        return true;
    }
    // Clip first. A dragged corner can cross the eye plane in first-person mode.
    private boolean rectangle(float left,float bottom,float right,float top){
        return rectangle(left,bottom,right,top,FLOOR);
    }
    private boolean rectangle(float left,float bottom,float right,float top,float height){
        a[0].set(left,height,-bottom);
        a[1].set(right,height,-bottom);
        a[2].set(right,height,-top);
        a[3].set(left,height,-top);
        count=4;
        Vec3[] src=a,dst=b;
        for(Plane plane:view.cam.frustum.planes){
            int n=0;
            Vec3 prev=src[count-1];
            float dp=plane.distance(prev);
            for(int i=0;i<count;i++){
                Vec3 p=src[i];
                float d=plane.distance(p);
                if((d>=0)!=(dp>=0))dst[n++].set(prev).lerp(p,dp/(dp-d));
                if(d>=0)dst[n++].set(p);
                prev=p;dp=d;
            }
            if(n<3)return false;
            Vec3[] swap=src;src=dst;dst=swap;
            count=n;
        }
        for(int i=0;i<count;i++){a[i].set(src[i]);project(a[i]);}
        return true;
    }
    private void fill(Color color,float alpha){
        Draw.color(color,alpha);
        for(int i=2;i<count;i++)Fill.tri(a[0].x,a[0].y,a[i-1].x,a[i-1].y,a[i].x,a[i].y);
    }
    private void border(Color color,float opacity,float width,boolean corners){
        Draw.color(color,opacity);
        Lines.stroke(width);
        for(int i=0;i<count;i++){
            Vec3 s=a[i],t=a[(i+1)%count];
            if(Mathf.dst2(s.x,s.y,t.x,t.y)<.2f)continue;
            if(corners){
                float k=Math.min(.29f,14f/Mathf.dst(s.x,s.y,t.x,t.y));
                Lines.line(s.x,s.y,Mathf.lerp(s.x,t.x,k),Mathf.lerp(s.y,t.y,k),false);
                Lines.line(t.x,t.y,Mathf.lerp(t.x,s.x,k),Mathf.lerp(t.y,s.y,k),false);
            }else Lines.line(s.x,s.y,t.x,t.y,false);
        }
    }
    void footprint(float x,float y,int size,Color color,float opacity,boolean fallback){
        float r=size*.5f;
        if(!rectangle(x-r,y-r,x+r,y+r))return;
        if(fallback)fill(color,opacity*.35f);
        border(shadow,opacity*.74f,4f,!fallback);
        border(color,opacity,2.1f,!fallback);
    }
    void arrow(float x,float y,int size,int rotation,boolean valid,float alpha){
        float dx=Geometry.d4x(rotation),dy=Geometry.d4y(rotation);
        if(!point(from,x,y) || !point(to,x+dx*size*.5f,y+dy*size*.5f))return;
        arrowHead(valid,alpha);
    }
    private void arrowHead(boolean valid,float alpha){
        float len=Mathf.dst(from.x,from.y,to.x,to.y);
        if(len<.1f)return;
        float ux=(to.x-from.x)/len,uy=(to.y-from.y)/len;
        float radius=Mathf.clamp(len*.54f,8,17);
        float px=to.x+ux*(radius*.58f+2),py=to.y+uy*(radius*.58f+2);
        for(int i=0;i<2;i++){
            float r=radius+(i==0?2.8f:0);
            Draw.color(i==0?shadow:valid?cream:red,alpha);
            Fill.tri(px+ux*r,py+uy*r,px-ux*r*.55f-uy*r*.8f,py-uy*r*.55f+ux*r*.8f,
                px-ux*r*.55f+uy*r*.8f,py-uy*r*.55f-ux*r*.8f);
        }
    }
    // Clip in world space before projecting, including the near plane in first person.
    private void dash(float x,float y,float tx,float ty,float alpha,float width){
        from.set(x,FLOOR,-y);to.set(tx,FLOOR,-ty);
        for(Plane plane:view.cam.frustum.planes){
            float a=plane.distance(from),b=plane.distance(to);
            if(a<0 && b<0)return;
            if(a<0)from.lerp(to,a/(a-b));
            else if(b<0)to.lerp(from,b/(b-a));
        }
        project(from);project(to);
        if(Mathf.dst2(from.x,from.y,to.x,to.y)<.2f)return;
        Draw.color(shadow,alpha*.92f);
        Lines.stroke(width+3.4f);
        Lines.line(from.x,from.y,to.x,to.y);
        Draw.color(cream,alpha);
        Lines.stroke(width);
        Lines.line(from.x,from.y,to.x,to.y,false);
    }
    void bridgeRay(int x,int y,int rotation,int range,float alpha){
        float dx=Geometry.d4x(rotation),dy=Geometry.d4y(rotation);
        // Count one dash per available tile. The crossbar marks the furthest center.
        for(int i=1;i<=range;i++){
            float start=i-.32f,end=Math.min(i+.32f,range);
            dash(x+dx*start,y+dy*start,x+dx*end,y+dy*end,alpha,3.5f);
        }
        float ex=x+dx*range,ey=y+dy*range;
        dash(ex-dy*.19f,ey+dx*.19f,ex+dy*.19f,ey-dx*.19f,alpha,3.5f);
    }
    void bridgeLink(int x,int y,int tx,int ty,float alpha){
        int dx=Integer.signum(tx-x),dy=Integer.signum(ty-y);
        if(Math.abs(tx-x)+Math.abs(ty-y)<2)return;
        // Match the direction of the actual deck; frame only the gap between supports.
        float h=1.12f,rx=dx==0?-.40f:.50f,ry=dy==0?-.40f:.50f;
        if(rectangle(Math.min(x,tx)+rx,Math.min(y,ty)+ry,Math.max(x,tx)-rx,Math.max(y,ty)-ry,h)){
            border(shadow,alpha*.8f,4.2f,false);
            border(cream,alpha,2.1f,false);
        }
        if(point(from,x+dx*.30f,y+dy*.30f,h) && point(to,x+dx*.87f,y+dy*.87f,h))
            arrowHead(true,alpha);
    }
    private void segment(float x,float y,float tx,float ty,Color color,float alpha,float width){
        from.set(x,FLOOR,-y);to.set(tx,FLOOR,-ty);
        for(Plane plane:view.cam.frustum.planes){
            float d0=plane.distance(from),d1=plane.distance(to);
            if(d0<0 && d1<0)return;
            if(d0<0)from.lerp(to,d0/(d0-d1));
            else if(d1<0)to.lerp(from,d1/(d1-d0));
        }
        project(from);project(to);
        if(Mathf.dst2(from.x,from.y,to.x,to.y)<.2f)return;
        Draw.color(shadow,alpha*.72f);
        Lines.stroke(width+2.2f);
        Lines.line(from.x,from.y,to.x,to.y,false);
        Draw.color(color,alpha);
        Lines.stroke(width);
        Lines.line(from.x,from.y,to.x,to.y,false);
    }
    void rangeCircle(float cx,float cy,float radiusTiles,Color color,float alpha){
        if(!(radiusTiles>.1f) || !Float.isFinite(radiusTiles) || alpha<=0)return;
        int segs=Mathf.clamp(Math.round(radiusTiles*3f),32,84);
        float step=Mathf.PI2/segs;
        float px=cx+radiusTiles,py=cy;
        for(int i=1;i<=segs;i++){
            float ang=i*step;
            float nx=cx+Mathf.cos(ang)*radiusTiles,ny=cy+Mathf.sin(ang)*radiusTiles;
            segment(px,py,nx,ny,color,alpha,2.0f);
            px=nx;py=ny;
        }
    }
    void rangeSquare(float cx,float cy,float sizeTiles,Color color,float alpha){
        float r=sizeTiles*.5f;
        if(alpha<=0 || !rectangle(cx-r,cy-r,cx+r,cy+r))return;
        border(shadow,alpha*.72f,4.2f,false);
        border(color,alpha,2.0f,false);
    }
    void area(int x0,int y0,int x1,int y1,float alpha,float edge){
        if(!rectangle(Math.min(x0,x1)-.5f,Math.min(y0,y1)-.5f,Math.max(x0,x1)+.5f,Math.max(y0,y1)+.5f))return;
        fill(red,alpha);
        border(shadow,edge*.94f,6f,false);
        border(red,edge,3.4f,false);
    }
    void remove(float x,float y,int size,float alpha,boolean outline){
        float r=size*.5f;
        if(outline && rectangle(x-r,y-r,x+r,y+r)){
            fill(red,alpha*.21f);
            border(red,alpha,2.5f,false);
        }
        if(!point(from,x,y))return;
        float mark=6;
        if(point(to,x+r,y))mark=Mathf.clamp(Mathf.dst(from.x,from.y,to.x,to.y)*.45f,2.2f,11);
        for(int i=0;i<2;i++){
            Draw.color(i==0?shadow:red,alpha);
            float d=mark+(i==0?1.5f:0);
            Fill.square(from.x,from.y,d,45f);
        }
    }
    void ends(int x0,int y0,int x1,int y1,float opacity){
        float sx=x1<x0?-.5f:.5f,sy=y1<y0?-.5f:.5f;
        if(point(from,x0-sx,y0-sy) || point(from,x0,y0)){
            Draw.color(shadow,opacity);Fill.square(from.x,from.y,7);
            Draw.color(red,opacity);Fill.square(from.x,from.y,5);
            Draw.color(white,opacity);Fill.square(from.x,from.y,2);
        }
        if(point(to,x1+sx,y1+sy) || point(to,x1,y1)){
            Draw.color(shadow,opacity);Fill.square(to.x,to.y,7.5f,45);
            Draw.color(white,opacity);Fill.square(to.x,to.y,5.5f,45);
            Draw.color(red,opacity);Fill.square(to.x,to.y,3.2f,45);
        }else{
            // The mouse can be on the visible edge of a cell whose center is offscreen.
            to.set(view.x+Core.input.mouseX()*view.getWidth()/Core.graphics.getWidth(),
                   view.y+Core.input.mouseY()*view.getHeight()/Core.graphics.getHeight(),0);
        }
        var font=Fonts.outline;
        if(font==null)return;
        text.setLength(0);
        text.append(Math.abs(x1-x0)+1).append(font.getData().hasGlyph('×')?" × ":" x ")
            .append(Math.abs(y1-y0)+1).append("    (").append(x0).append(", ").append(y0)
            .append(font.getData().hasGlyph('→')?") → (":") -> (").append(x1).append(", ").append(y1).append(')');
        layout.setText(font,text,ink.set(white).a(opacity),0,Align.left,false);
        float w=layout.width+22,h=layout.height+16;
        float left=to.x+16,low=to.y+18;
        if(left+w>view.x+view.getWidth()-5)left=to.x-w-16;
        if(low+h>view.y+view.getHeight()-5)low=to.y-h-18;
        left=Mathf.clamp(left,view.x+4,Math.max(view.x+4,view.x+view.getWidth()-w-4));
        low=Mathf.clamp(low,view.y+4,Math.max(view.y+4,view.y+view.getHeight()-h-4));
        Draw.color(shadow,opacity*.94f);Fill.crect(left,low,w,h);
        Draw.color(red,opacity);Fill.crect(left,low,4,h);
        Draw.color();
        font.draw(layout,Math.round(left+13),Math.round(low+h-8));
    }
}
