package dimension;

import arc.Core;
import arc.graphics.*;
import arc.graphics.gl.Shader;
import arc.math.Mathf;
import arc.util.Log;
import arc.util.Time;
import mindustry.Vars;
import mindustry.world.Tile;
import mindustry.world.blocks.environment.Floor;

/** Local visual relief. The world's tiles, hit tests and building bases stay at y=0. */
final class Terrain {
    static final String setting="dimension-terrain";
    static final int SIZE=8, BORDER=SIZE+2;
    static final int OFF=0, NORMAL=1, HIGH=2;

    enum Kind {flat,grass,dirt,mud,moss,spores,sand,stone,snow}
    static Kind kind(Floor f){
        if(f==null || f.isLiquid)return Kind.flat;
        return switch(f.name){
            case "grass" -> Kind.grass;
            case "dirt" -> Kind.dirt;
            case "mud" -> Kind.mud;
            case "moss" -> Kind.moss;
            case "spore-moss" -> Kind.spores;
            case "sand-floor","darksand","regolith" -> Kind.sand;
            case "snow","ice-snow" -> Kind.snow;
            case "stone","crater-stone","char","basalt","dacite","rhyolite","rhyolite-crater",
                 "rough-rhyolite","yellow-stone","carbon-stone","ferric-stone","ferric-craters",
                 "beryllic-stone","crystalline-stone","crystal-floor","yellow-stone-plates",
                 "red-stone","dense-red-stone","arkyic-stone","shale","salt" -> Kind.stone;
            default -> Kind.flat;
        };
    }

    // A single packed attribute stores tint and material. The alpha byte identifies
    // the base (0), an edge (32), a pebble (64) or the bend of a blade (128..254).
    static final String VERT=Atmosphere.VERT+"""
        attribute vec3 a_pos;
        attribute vec2 a_uv;
        attribute vec4 a_color;
        uniform mat4 u_view;
        uniform vec3 u_eye;
        uniform vec2 u_fade;
        uniform float u_time;
        varying vec2 v_uv;
        varying vec3 v_color;
        varying float v_mode;
        void main(){
            vec3 p=a_pos;
            float range=distance(vec3(p.x,0.0,p.z),u_eye);
            float amount=1.0-smoothstep(u_fade.x,u_fade.y,range);
            p.y*=amount;
            v_uv=a_uv;
            float m=a_color.a;
            if(m<0.2){
                v_color=mix(vec3(1.0),a_color.rgb*(255.0/128.0),amount);
                v_mode=m<0.05?0.0:1.0;
            }else{
                // Sink tiny objects below the surface before the flat tiles take over.
                float drop=1.0-amount;
                p.y-=0.095*drop*drop*drop;
                if(m<0.4){
                    v_color=a_color.rgb*(255.0/128.0);
                    v_mode=0.0;
                }else{
                    float flex=max(0.0,(m-128.0/255.0)*2.0);
                    float breeze=sin(1.5*p.x+1.12*p.z+u_time)+0.42*sin(3.1*p.z+u_time*1.73);
                    p.xz+=vec2(0.014,-0.006)*breeze*flex*flex*amount;
                    v_color=a_color.rgb;
                    v_mode=2.0;
                }
            }
            v_site=p.xz;
            gl_Position=u_view*vec4(p,1.0);
        }
        """;
    static final String FRAG=Atmosphere.FRAG+"""
        uniform sampler2D u_tex;
        varying vec2 v_uv;
        varying vec3 v_color;
        varying float v_mode;
        void main(){
            if(v_mode>1.5){gl_FragColor=air(vec4(v_color,1.0));return;}
            vec4 c=texture2D(u_tex,v_uv);
            if(v_mode>0.5){gl_FragColor=air(vec4(c.rgb*v_color,c.a));return;}
            vec3 base=mix(vec3(0.22,0.235,0.26),c.rgb,c.a);
            gl_FragColor=air(vec4(base*v_color,1.0));
        }
        """;

    static final class Patch {
        final Floor[] floors=new Floor[BORDER*BORDER];
        final Kind[] kinds=new Kind[BORDER*BORDER];
        final boolean[] exposed=new boolean[BORDER*BORDER];
        int x=-1,y=-1,seen;
        long detailed;
        Mesh mesh;
        Texture[] pages;
        int[] starts;
        int pageCount;
        int nIndices;

        // Compare identities, including a one-tile halo for continuous slopes and
        // blended edges. A placed/removed block invalidates only affected patches.
        boolean update(int left,int bottom){
            boolean changed=x!=left || y!=bottom;
            x=left;y=bottom;
            long mask=0;
            for(int dy=-1,k=0;dy<=SIZE;dy++)for(int dx=-1;dx<=SIZE;dx++,k++){
                Tile t=Vars.world.tile(x+dx,y+dy);
                Floor floor=t==null?null:t.floor();
                boolean free=t!=null && t.build==null && t.block().isAir() && t.overlay().isAir();
                if(floors[k]!=floor || exposed[k]!=free || kinds[k]==null){
                    Kind surface=free?kind(floor):Kind.flat;
                    if(floors[k]!=floor || kinds[k]!=surface)changed=true;
                    floors[k]=floor;
                    kinds[k]=surface;
                    exposed[k]=free;
                }
                if(kinds[k]!=Kind.flat && dx>=0 && dx<SIZE && dy>=0 && dy<SIZE)
                    mask|=1L<<(dy*SIZE+dx);
            }
            detailed=mask;
            return changed;
        }
        void draw(Shader shader){
            for(int i=0;i<pageCount;i++){
                pages[i].bind(0);
                mesh.render(shader,Gl.triangles,starts[i],starts[i+1]-starts[i]);
            }
        }
        void release(){
            if(mesh!=null)mesh.dispose();
            mesh=null;
            pages=null;starts=null;pageCount=nIndices=0;
        }
    }

    // The largest detail diameter, including the halo, fits inside 16x16 slots.
    private final Patch[] cache=new Patch[16*16];
    final WaterSurface water=new WaterSurface();
    private TerrainMesh builder;
    private Shader shader;
    private boolean disabled;
    private int frame;
    int rebuilt,draws,triangles,tiles;
    private static int slot(int x,int y){
        return ((x>>3)&15) | (((y>>3)&15)<<4);
    }
    private static boolean visible(Dimension.View view,int x,int y){
        // A bounding sphere around a flat patch extends several storeys above it.
        // Use half-extents, with space for blades and the ore submission bounds.
        return (!view.cam.active || view.cam.inRange(x+3.5f,-y-3.5f,6.1f)) &&
            view.cam.frustum.containsBounds(x+3.5f,.18f,-y-3.5f,4.25f,.75f,4.25f);
    }
    private void detail(Dimension.View view,int x0,int y0,int x1,int y1,int quality){
        var camera=view.cam;
        float far=quality==HIGH?46:35;
        var eye=camera.position;
        if(eye.y>=far)return;
        boolean bound=false;
        for(int y=y0;y<=y1;y+=SIZE)for(int x=x0;x<=x1;x+=SIZE){
            float dx=Math.max(0,Math.abs(eye.x-x-3.5f)-4);
            float dz=Math.max(0,Math.abs(eye.z+y+3.5f)-4);
            if(dx*dx+dz*dz+eye.y*eye.y>=far*far || !visible(view,x,y))continue;
            int n=slot(x,y);
            Patch p=cache[n];
            if(p==null)cache[n]=p=new Patch();
            p.seen=frame;
            if(p.update(x,y)){
                if(p.detailed==0)p.release();
                else{
                    if(builder==null)builder=new TerrainMesh();
                    builder.build(view,p);
                    rebuilt++;
                }
            }
            if(p.detailed==0)continue;
            if(!bound){
                if(shader==null)shader=new Shader(VERT,FRAG);
                shader.bind();
                Atmosphere.bind(camera,shader);
                shader.setUniformMatrix4("u_view",camera.combined.val);
                shader.setUniformf("u_eye",eye.x,eye.y,eye.z);
                shader.setUniformf("u_fade",quality==HIGH?31f:21f,far);
                shader.setUniformf("u_time",Time.time*.029f);
                shader.setUniformi("u_tex",0);
                bound=true;
            }
            p.draw(shader);
            draws+=p.pageCount;
            triangles+=p.nIndices/3;
            tiles+=Long.bitCount(p.detailed);
        }
    }

    void draw(Dimension.View view,int x0,int y0,int x1,int y1,int level){
        frame++;
        draws=triangles=tiles=rebuilt=0;
        int left=x0&-SIZE,bottom=y0&-SIZE;
        if(!disabled && level>OFF){
            try{
                detail(view,left,bottom,x1,y1,level);
            }catch(RuntimeException e){
                // Terrain is the first pass. Drop the partial pass and use the
                // original ground renderer if a driver rejects the extra shader.
                Log.err("Dimension ground detail disabled for this view",e);
                disabled=true;
                dispose();
                Gl.clear(Gl.colorBufferBit|Gl.depthBufferBit);
            }
        }
        boolean animated=water.draw(view.cam,x0,y0,x1,y1,GraphicsOptions.water());
        view.geo.begin(view.cam);
        for(int y=bottom;y<=y1;y+=SIZE)for(int x=left;x<=x1;x+=SIZE){
            if(!visible(view,x,y))continue;
            Patch p=cache[slot(x,y)];
            long mask=p!=null && p.seen==frame && p.x==x && p.y==y?p.detailed:0;
            if(mask==-1L)continue;
            int endY=Math.min(y+SIZE-1,y1),endX=Math.min(x+SIZE-1,x1);
            for(int ty=Math.max(y,y0);ty<=endY;ty++)for(int tx=Math.max(x,x0);tx<=endX;tx++){
                if((mask&(1L<<((ty-y)*SIZE+tx-x)))!=0)continue;
                Tile t=Vars.world.tile(tx,ty);
                if(t==null)continue;
                if(animated && water.drawn(tx,ty)){
                    if(water.bank(tx,ty))view.groundEdges.draw(view.geo,t,true);
                    view.overlay(t);
                }else view.floor(t);
            }
        }
        view.geo.flush();
        for(int i=0;i<cache.length;i++){
            Patch p=cache[i];
            if(p!=null && (level==OFF || frame-p.seen>60)){
                p.release();
                cache[i]=null;
            }
        }
    }
    void dispose(){
        water.dispose();
        for(int i=0;i<cache.length;i++)if(cache[i]!=null){
            cache[i].release();
            cache[i]=null;
        }
        if(shader!=null)shader.dispose();
        shader=null;
        builder=null;
    }
}
