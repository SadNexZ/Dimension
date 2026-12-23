package dimension;

import arc.graphics.*;
import arc.graphics.gl.Shader;
import arc.math.Mathf;
import arc.util.Log;
import arc.util.Time;
import mindustry.Vars;
import mindustry.content.Blocks;
import mindustry.content.Liquids;
import mindustry.world.Tile;
import mindustry.world.blocks.environment.Floor;
import java.util.Arrays;

/** Only the visual surface is displaced. Game tiles and the input plane stay at y=0. */
final class WaterSurface {
    private static final int SIZE=16, ROW=SIZE+2, LOCK=8;
    private static final int SAND=1, DARK=2, SPORES=3, BLUE=4, PURPLE=5, DEEP=6, ABYSS=7;
    static boolean isWater(Floor f){
        return f!=null && f.isLiquid && Liquids.water!=null && f.liquidDrop==Liquids.water;
    }
    private static byte sample(Tile t){
        if(t==null)return -1; // The edge of the map is not a beach.
        Floor f=t.floor();
        if(!isWater(f))return 0;
        int kind=f==Blocks.sandWater?SAND:f==Blocks.darksandWater?DARK:
            f==Blocks.darksandTaintedWater?SPORES:f==Blocks.taintedWater?PURPLE:
            f==Blocks.deepTaintedWater?ABYSS:f.drownTime>0?DEEP:BLUE;
        if(t.build!=null || !t.block().isAir() || !t.overlay().isAir())kind|=LOCK;
        return (byte)kind;
    }

    // The one-tile border supplies identical samples on both sides of a mesh seam.
    static final class Patch {
        final byte[] field=new byte[ROW*ROW];
        final boolean[] banks=new boolean[SIZE*SIZE];
        int x=-1,y=-1,seen,steps,count,length;
        Mesh mesh;
        boolean update(int left,int bottom,int n){
            boolean dirty=x!=left || y!=bottom || steps!=n;
            x=left;y=bottom;steps=n;count=0;
            for(int j=-1,k=0;j<=SIZE;j++)for(int i=-1;i<=SIZE;i++,k++){
                byte value=sample(Vars.world.tile(x+i,y+j));
                if(field[k]!=value){field[k]=value;dirty=true;}
                if(value>0 && i>=0 && i<SIZE && j>=0 && j<SIZE)count++;
            }
            return dirty;
        }
        void release(){
            if(mesh!=null)mesh.dispose();
            mesh=null;
            length=0;
        }
    }

    static final class Builder {
        static final int STRIDE=7, MAX=SIZE*4;
        static final VertexAttribute[] layout={new VertexAttribute(2,"a_site"),
            new VertexAttribute(4,"a_water"),new VertexAttribute(1,"a_lift")};
        final float[] vertices=new float[(MAX+1)*(MAX+1)*STRIDE];
        final short[] indices=new short[MAX*MAX*6];
        final short[] ids=new short[(MAX+1)*(MAX+1)];
        int vc,ic;

        private static float ease(float f){return f*f*(3f-2f*f);}
        private short vertex(Patch p,int i,int j){
            int index=j*(SIZE*p.steps+1)+i;
            if(ids[index]>=0)return ids[index];
            float x=i/(float)p.steps-.5f,y=j/(float)p.steps-.5f;
            int ix=Mathf.floor(x),iy=Mathf.floor(y);
            float u=x-ix,v=y-iy,wx=ease(u),wy=ease(v);
            float sum=0,depth=0,taint=0,dark=0,shore2=.25f,locked=0;
            for(int dy=0;dy<2;dy++)for(int dx=0;dx<2;dx++){
                int value=p.field[(iy+1+dy)*ROW+ix+1+dx];
                if(value<0)continue;
                float weight=(dx==0?1-wx:wx)*(dy==0?1-wy:wy);
                if(value==0){
                    float a=Math.max(0,Math.abs(u-dx)-.5f),b=Math.max(0,Math.abs(v-dy)-.5f);
                    shore2=Math.min(shore2,a*a+b*b);
                    continue;
                }
                if((value&LOCK)!=0)locked+=weight;
                int k=value&7;
                sum+=weight;
                if(k>=BLUE)depth+=weight*(k>=DEEP?1f:.5f);
                if(k==SPORES || k==PURPLE || k==ABYSS)taint+=weight;
                if(k==SPORES || k==DARK)dark+=weight;
            }
            // Every emitted vertex touches at least one wet tile. Dry neighbors
            // affect the shore distance, never the color of the adjacent water.
            float shore=2f*(float)Math.sqrt(shore2);
            int at=vc*STRIDE;
            vertices[at++]=p.x+x;
            vertices[at++]=p.y+y;
            vertices[at++]=depth/sum;
            vertices[at++]=taint/sum;
            vertices[at++]=dark/sum;
            vertices[at++]=shore;
            vertices[at]=Mathf.clamp(2*shore-1)*Mathf.clamp(1-locked*4);
            return ids[index]=(short)vc++;
        }
        void build(Patch p){
            vc=ic=0;
            Arrays.fill(ids,(short)-1);
            int n=p.steps;
            for(int y=0;y<SIZE;y++)for(int x=0;x<SIZE;x++){
                int k=(y+1)*ROW+x+1;
                if(p.field[k]<=0)continue;
                boolean bank=false;
                for(int j=-1;j<=1;j++)for(int i=-1;i<=1;i++)
                    if(p.field[k+j*ROW+i]==0)bank=true;
                p.banks[y*SIZE+x]=bank;
                for(int j=y*n;j<(y+1)*n;j++)for(int i=x*n;i<(x+1)*n;i++){
                    short a=vertex(p,i,j),b=vertex(p,i+1,j),c=vertex(p,i+1,j+1),d=vertex(p,i,j+1);
                    indices[ic++]=a; indices[ic++]=b; indices[ic++]=c;
                    indices[ic++]=c; indices[ic++]=d; indices[ic++]=a;
                }
            }
            if(p.mesh==null || p.mesh.getMaxVertices()<vc || p.mesh.getMaxIndices()<ic){
                p.release();
                p.mesh=new Mesh(true,vc,ic,layout);
            }
            p.mesh.setVertices(vertices,0,vc*STRIDE);
            p.mesh.setIndices(indices,0,ic);
            p.length=ic;
        }
    }

    // A diameter of 257 tiles with a partial patch on either end fits in 32 slots.
    private final Patch[] cache=new Patch[32*32];
    private Builder builder;
    private Texture texture;
    private Shader shader;
    private int frame;
    private boolean disabled;
    int draws,tiles,triangles,rebuilt;
    private static int slot(int x,int y){return ((x>>4)&31)|(((y>>4)&31)<<5);}
    boolean drawn(int x,int y){
        Patch p=cache[slot(x,y)];
        return p!=null && p.seen==frame && p.count>0 &&
            p.field[((y&15)+1)*ROW+(x&15)+1]>0;
    }
    boolean bank(int x,int y){return cache[slot(x,y)].banks[(y&15)*SIZE+(x&15)];}

    private void bind(SceneCamera cam,int x0,int y0,int x1,int y1,int level){
        if(shader==null)shader=new Shader(WaterShader.VERT,WaterShader.FRAG);
        if(texture==null)texture=WaterShader.texture();
        texture.bind(0);
        shader.bind();
        Atmosphere.bind(cam,shader);
        shader.setUniformMatrix4("u_view",cam.combined.val);
        shader.setUniformi("u_waves",0);
        shader.setUniformf("u_time",Time.time/60f);
        shader.setUniformf("u_full",level==2?1f:0f);
        shader.setUniformf("u_eye",cam.position.x,cam.position.y,cam.position.z);
        shader.setUniformf("u_bounds",x0-.5f,y0-.5f,x1+.5f,y1+.5f);
        shader.setUniformf("u_look",-cam.direction.x,-cam.direction.y,-cam.direction.z,cam.perspective?1f:0f);
    }
    boolean draw(SceneCamera cam,int x0,int y0,int x1,int y1,int level){
        frame++;
        draws=tiles=triangles=rebuilt=0;
        if(disabled)return false;
        try{
            if(level>0)for(int y=y0&-SIZE;y<=y1;y+=SIZE)for(int x=x0&-SIZE;x<=x1;x+=SIZE){
                if(cam.active && !cam.inRange(x+7.5f,-y-7.5f,12f))continue;
                if(!cam.frustum.containsBounds(x+7.5f,0,-y-7.5f,8.5f,.75f,8.5f))continue;
                int index=slot(x,y);
                Patch p=cache[index];
                if(p==null)cache[index]=p=new Patch();
                p.seen=frame;
                if(p.update(x,y,level==2?4:2)){
                    if(p.count==0)p.release();
                    else{
                        if(builder==null)builder=new Builder();
                        builder.build(p);
                        rebuilt++;
                    }
                }
                if(p.count==0)continue;
                if(draws==0)bind(cam,x0,y0,x1,y1,level);
                p.mesh.render(shader,Gl.triangles,0,p.length);
                draws++;
                tiles+=p.count;
                triangles+=p.length/3;
            }
        }catch(RuntimeException e){
            Log.err("Dimension water disabled for this view",e);
            disabled=true;
            dispose();
            return false;
        }
        for(int i=0;i<cache.length;i++){
            Patch p=cache[i];
            if(p!=null && (level==0 || frame-p.seen>8)){
                p.release();
                cache[i]=null;
            }
        }
        return draws>0;
    }
    void dispose(){
        for(int i=0;i<cache.length;i++)if(cache[i]!=null){
            cache[i].release();
            cache[i]=null;
        }
        if(shader!=null)shader.dispose();
        if(texture!=null)texture.dispose();
        texture=null;
        shader=null;
        builder=null;
    }
}
