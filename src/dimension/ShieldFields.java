package dimension;

import arc.graphics.*;
import arc.graphics.g2d.Draw;
import arc.graphics.gl.Shader;
import arc.math.Mathf;
import arc.util.Log;
import arc.util.Time;
import mindustry.Vars;
import mindustry.content.Blocks;
import mindustry.gen.Building;
import mindustry.world.Block;
import mindustry.world.blocks.defense.BaseShield;
import mindustry.world.blocks.defense.ForceProjector;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.IdentityHashMap;
import static mindustry.Vars.tilesize;

/** Projector fields are drawn by buildings in 2D, outside the particle queue.
 * Read their live state once per 3D frame without invoking Building.draw(). */
final class ShieldFields {
    static final float FADE_TICKS=34f;
    private static final class Field {
        final Building source;
        final Color color=new Color();
        float x,z,radius,angle,hit,off,dist;
        int sides,seen;
        Field(Building source){this.source=source;}
    }
    private static final Comparator<Field> farFirst=(a,b)->Float.compare(b.dist,a.dist);
    private final IdentityHashMap<Building,Field> live=new IdentityHashMap<>();
    private final ArrayList<Field> order=new ArrayList<>();
    private final HashMap<Integer,Mesh> footprints=new HashMap<>();
    private Mesh fine,coarse;
    private Shader shader;
    private int frame;
    private float lastTime,delta;
    private boolean disabled;
    int drawn,fading;

    void begin(){
        frame++;
        drawn=fading=0;
        delta=Math.max(0,Time.time-lastTime);
        lastTime=Time.time;
    }
    void observe(SceneCamera cam,Building b){
        if(disabled || b==null || b.dead || !b.enabled || b.efficiency<=0 || b.team==null)return;
        float radius,hit,angle=0;
        int sides;
        Color color=b.team.color;
        if(b instanceof ForceProjector.ForceBuild f && b.block instanceof ForceProjector type){
            if(f.broken)return;
            radius=f.realRadius()/tilesize;
            hit=f.hit;
            sides=type.sides;
            angle=type.shieldRotation;
        }else if(b instanceof BaseShield.BaseShieldBuild s && b.block instanceof BaseShield type){
            if(s.broken)return;
            radius=s.radius()/tilesize;
            hit=s.hit;
            sides=type.sides;
            if(type.shieldColor!=null)color=type.shieldColor;
        }else return;
        float x=b.x/tilesize,z=-b.y/tilesize;
        if(!(radius>.02f) || !Float.isFinite(radius) || !cam.inRange(x,z,radius+.5f))return;
        Field field=live.get(b);
        if(field==null){
            field=new Field(b);
            live.put(b,field);
            order.add(field);
        }
        field.x=x;field.z=z;field.radius=radius;
        field.hit=Mathf.clamp(hit);field.color.set(color);
        field.angle=angle;field.sides=Mathf.clamp(sides,3,128);
        field.seen=frame;
    }

    // A 50-tile base shield can cross the frame even with the projector
    // outside the tile loop. Query the game's existing per-type index.
    private void outside(SceneCamera cam,Block type,int x0,int y0,int x1,int y1){
        var teams=Vars.state.teams.present;
        for(int i=0;i<teams.size;i++){
            var buildings=teams.get(i).buildingTypes.get(type);
            if(buildings==null)continue;
            for(int j=0;j<buildings.size;j++){
                var b=buildings.get(j);
                if(b.tile!=null && (b.tile.x<x0 || b.tile.x>x1 || b.tile.y<y0 || b.tile.y>y1))
                    observe(cam,b);
            }
        }
    }
    void draw(SceneCamera cam,int x0,int y0,int x1,int y1){
        if(disabled)return;
        outside(cam,Blocks.forceProjector,x0,y0,x1,y1);
        outside(cam,Blocks.shieldProjector,x0,y0,x1,y1);
        outside(cam,Blocks.largeShieldProjector,x0,y0,x1,y1);
        for(int i=order.size()-1;i>=0;i--){
            Field f=order.get(i);
            if(f.seen==frame){
                f.off=Math.max(0,f.off-delta/16f);
            }else{
                // Remember the last energized surface through a break, power
                // cut or demolition, even if realRadius() immediately hits zero.
                f.off+=delta/FADE_TICKS;
                f.hit=Math.max(0,f.hit-delta*.1f);
                if(f.off>=1 || !cam.inRange(f.x,f.z,f.radius+.5f)){
                    live.remove(f.source);order.remove(i);
                    continue;
                }
            }
            f.dist=cam.position.dst2(f.x,0,f.z);
        }
        if(order.isEmpty())return;
        if(order.size()>1)order.sort(farFirst);
        boolean blend=Gl.isEnabled(Gl.blend);
        try{
            for(int i=0;i<order.size();i++){
                Field f=order.get(i);
                if(!cam.frustum.containsSphere(f.x,0,f.z,f.radius+1.5f))continue;
                if(drawn==0){
                    if(shader==null)shader=new Shader(ShieldShader.VERT,ShieldShader.FRAG);
                    shader.bind();
                    Atmosphere.bind(cam,shader);
                    shader.setUniformMatrix4("u_view",cam.combined.val);
                    Blending.normal.apply();
                    Gl.depthMask(false);
                }
                paint(cam,f);
                drawn++;
                if(f.off>0)fading++;
            }
        }catch(RuntimeException e){
            Log.err("Dimension shield surfaces disabled for this view",e);
            disabled=true;
            dispose();
        }finally{
            Gl.disable(Gl.cullFace);
            Gl.cullFace(Gl.back);
            Gl.depthMask(true);
            if(blend)Draw.getBlend().apply();
            else Gl.disable(Gl.blend);
        }
    }
    private void paint(SceneCamera cam,Field f){
        float r=f.radius*(1f-.28f*f.off*f.off);
        float y=Math.min(.9f,r*.12f);
        float size=Mathf.sqrt(r*r+y*y);
        shader.setUniformf("u_phase",Time.time/60f,f.off,Mathf.cosDeg(f.angle),Mathf.sinDeg(f.angle));
        shader.setUniformf("u_team",f.color.r,f.color.g,f.color.b,f.hit);
        if(cam.perspective){
            shader.setUniformf("u_eye",(cam.position.x-f.x)/size,(cam.position.y-y)/size,
                (cam.position.z-f.z)/size,1f);
        }else shader.setUniformf("u_eye",-cam.direction.x,-cam.direction.y,-cam.direction.z,0f);
        // The outline marks collision coverage only while the field is live.
        if(f.seen==frame){
            Mesh border=footprints.computeIfAbsent(f.sides,ShieldMesh::footprint);
            shader.setUniformf("u_sphere",f.x,.105f,f.z,f.radius);
            border.render(shader,Gl.triangles,0,border.getNumVertices());
        }
        boolean simple=cam.effects==0 || f.dist>f.radius*f.radius*36;
        if(simple && coarse==null)coarse=ShieldMesh.sphere(2);
        if(!simple && fine==null)fine=ShieldMesh.sphere(3);
        Mesh globe=simple?coarse:fine;
        shader.setUniformf("u_sphere",f.x,y,f.z,size);
        Gl.enable(Gl.cullFace);
        Gl.cullFace(Gl.front);
        globe.render(shader,Gl.triangles,0,globe.getNumVertices());
        Gl.cullFace(Gl.back);
        globe.render(shader,Gl.triangles,0,globe.getNumVertices());
        Gl.disable(Gl.cullFace);
    }
    void dispose(){
        live.clear();order.clear();
        if(fine!=null)fine.dispose();
        if(coarse!=null)coarse.dispose();
        if(shader!=null)shader.dispose();
        for(var border:footprints.values())border.dispose();
        footprints.clear();
        shader=null;fine=coarse=null;
    }
}
