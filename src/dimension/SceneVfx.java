package dimension;

import arc.graphics.*;
import arc.graphics.g3d.Camera3D;
import arc.math.Mathf;
import arc.util.Time;
import mindustry.gen.*;
import static mindustry.Vars.tilesize;
import static dimension.EffectMesh.pack;

/** Volumetric companions to the stock particles. Reads simulation state only. */
final class SceneVfx {
    final WorldEffects out;
    SceneVfx(WorldEffects out){this.out=out;}
    void draw(Camera3D camera,float x,float z,float radius){
        if(Groups.unit!=null)for(Unit u:Groups.unit){
            if(u.dead || u instanceof BlockUnitc || u.type==null || u.team==null)continue;
            if(!u.within(x*tilesize,-z*tilesize,(radius+12)*tilesize))continue;
            float px=u.x/tilesize,pz=-u.y/tilesize,r=Math.max(.35f,u.hitSize/(2*tilesize));
            if(camera instanceof SceneCamera cam && cam.hiddenPilot==u)continue;
            if(!camera.frustum.containsSphere(px,Actors.altitude(u),pz,r*2.6f+5))continue;
            boolean plume=!(camera instanceof SceneCamera cam) || cam.effects==2 && cam.detailed(px,pz);
            unit(u,px,pz,r,plume);
        }
    }
    void unit(Unit u,float x,float z,float r,boolean plume){
        float h=Actors.baseHeight(u);
        out.shadow(x+.09f*h,.024f,z+.14f*h,r*1.83f,r*1.83f);
        if(!plume || u.elevation<=.01f || u.type.engines==null || !u.type.flying && !u.type.canBoost)return;
        float c=Mathf.cosDeg(u.rotation),s=Mathf.sinDeg(u.rotation);
        for(var jet:u.type.engines){
            float jx=x+(c*jet.y+s*jet.x)/tilesize,jz=z+(c*jet.x-s*jet.y)/tilesize;
            float heading=u.rotation-90+jet.rotation;
            float len=jet.radius/tilesize*(.82f+Mathf.clamp(u.vel.len()/Math.max(.01f,u.type.speed))*1.6f);
            float pulse=.93f+.07f*Mathf.sin(Time.time*.31f+u.id);
            float rad=jet.radius/tilesize*pulse*Mathf.clamp(u.elevation);
            float y=h+r*.16f;
            float dx=Mathf.cosDeg(heading)*len,dz=-Mathf.sinDeg(heading)*len;
            Color color=jet.color!=null?jet.color:u.type.engineColor!=null?u.type.engineColor:u.team.color;
            out.glow(jx,y,jz,rad*2.35f,color,.76f);
            out.beam(jx,y,jz,jx+dx,y,jz+dz,rad*.58f,rad*.04f,pack(color,.85f),pack(color,0));
            out.beam(jx,y,jz,jx+dx*.6f,y,jz+dz*.6f,rad*.3f,.003f,pack(Color.white,.94f),pack(color,.07f));
        }
    }
}
