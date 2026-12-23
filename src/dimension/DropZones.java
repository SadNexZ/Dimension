package dimension;

import arc.graphics.Color;
import arc.graphics.g2d.Draw;
import arc.graphics.g2d.Lines;
import arc.math.Mathf;
import arc.math.geom.Vec3;
import arc.util.Time;
import mindustry.Vars;
import static mindustry.Vars.tilesize;

// Drop zone visualiser
final class DropZones {

    static final float MARGIN=88f;
    private final Vec3 a=new Vec3(),b=new Vec3();
    private final Color pulse=new Color();
    int rings,dashes;

    static float opacity(float distance,float radius){
        return Mathf.clamp(1f-(distance-radius)/MARGIN);
    }
    void draw(SceneCamera cam,float left,float bottom,float width,float height){
        rings=dashes=0;
        if(Vars.player==null || Vars.spawner==null || Vars.player.dead() ||
           Vars.state.rules.fog || !Vars.state.hasSpawns())return;
        float radius=Vars.state.rules.dropZoneRadius;
        if(!(radius>0) || !Float.isFinite(radius))return;
        var spawns=Vars.spawner.getSpawns();
        pulse.set(Color.gray).lerp(Color.lightGray,Mathf.absin(Time.time,8f,1f));
        // Same spacing as Lines.dashCircle. Bound the work even on custom maps.
        int count=10+(int)Math.min(2038f,radius*.6f);
        count+=count&1;
        float r=radius/tilesize;
        float weight=Mathf.clamp(height*.005f,2.5f,6f);
        for(int n=0;n<spawns.size;n++){
            var tile=spawns.get(n);
            if(tile==null || !tile.within(Vars.player.x,Vars.player.y,radius+MARGIN))continue;
            float alpha=opacity(Vars.player.dst(tile),radius);
            float cx=tile.worldx()/tilesize,cz=-tile.worldy()/tilesize;
            if(alpha<=0 || !cam.inRange(cx,cz,r) || !cam.frustum.containsSphere(cx,0,cz,r+.1f))continue;
            int start=dashes;
            float step=2f*Mathf.pi/count;
            for(int i=0;i<count;i+=2){
                float s=i*step,t=(i+1)*step;
                a.set(cx-r*Mathf.sin(s),.04f,cz-r*Mathf.cos(s));
                b.set(cx-r*Mathf.sin(t),.04f,cz-r*Mathf.cos(t));
                if(!project(cam,width,height))continue;
                float ax=left+a.x,ay=bottom+a.y,bx=left+b.x,by=bottom+b.y;
                Draw.color(0.04f,0.055f,0.08f,.68f*alpha);
                Lines.stroke(weight+2f);
                Lines.line(ax,ay,bx,by,false);
                Draw.color(pulse,alpha);
                Lines.stroke(weight);
                Lines.line(ax,ay,bx,by,false);
                dashes++;
            }
            if(dashes>start)rings++;
        }
        if(dashes>0){Draw.color();Lines.stroke(1);}
    }
    private static float depth(SceneCamera cam,Vec3 p){
        return (p.x-cam.position.x)*cam.direction.x+(p.y-cam.position.y)*cam.direction.y+
            (p.z-cam.position.z)*cam.direction.z;
    }
    private boolean project(SceneCamera cam,float width,float height){

        float da=depth(cam,a),db=depth(cam,b);
        if(Math.max(da,db)<=cam.near || Math.min(da,db)>=cam.far)return false;
        if(da<cam.near)a.lerp(b,(cam.near-da)/(db-da));
        else if(db<cam.near)b.lerp(a,(cam.near-db)/(da-db));
        cam.project(a,0,0,width,height);
        cam.project(b,0,0,width,height);
        return Math.max(a.x,b.x)>=-5 && Math.min(a.x,b.x)<=width+5 &&
               Math.max(a.y,b.y)>=-5 && Math.min(a.y,b.y)<=height+5 &&
               Mathf.dst2(a.x,a.y,b.x,b.y)>.05f;
    }
}
