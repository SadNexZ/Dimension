package dimension;

import arc.Core;
import arc.graphics.*;
import arc.graphics.gl.Shader;
import arc.util.Log;
import java.util.*;
import static dimension.UnitModels.*;

/** Per-type batches keep each unit's own bone matrices, team, hit flash and shield. */
final class UnitBatch {
    private static final int COMPAT_ROWS=112,HW_ROWS=224,MAX_VERTICES=320000;
    private final IdentityHashMap<Rig,Group> groups=new IdentityHashMap<>();
    private final ArrayList<Group> active=new ArrayList<>();
    private final float[] staging=new float[HW_ROWS*4];
    private Shader shader;
    private boolean recording;
    boolean hardware,disabled;
    int calls,instances,allocated;

    void begin(SceneCamera camera){
        calls=instances=0;
        recording=camera.batch && !disabled;
    }
    boolean accepts(){
        if(!recording)return false;
        if(shader==null)try{
            compile();
        }catch(RuntimeException error){
            disabled=true;
            recording=false;
            Log.warn("Dimension: unit batching unavailable @",error.toString());
        }
        return recording;
    }
    private void compile(){
        if(BuildingBatch.canInstance()){
            try{
                shader=new Shader("#define HARDWARE\n#define GROUP_SIZE "+HW_ROWS+"\n"+VERT,FRAG);
                hardware=true;
                return;
            }catch(RuntimeException error){
                Log.warn("Dimension: unit instancing fallback @",error.toString());
            }
        }
        shader=new Shader("#define GROUP_SIZE "+COMPAT_ROWS+"\n"+VERT,FRAG);
    }
    private final class Group {
        final Rig rig;
        final int stride,limit;
        int count,copies=1;
        Mesh stream;
        float[] poses;
        Group(Rig rig){
            this.rig=rig;
            stride=8+rig.bones.length*12;
            limit=(hardware?HW_ROWS:COMPAT_ROWS)*4/stride;
            stream=rig.mesh;
            poses=new float[stride*2];
        }
        // Old GL drivers still benefit from drawing several units per call.
        // The duplicate vertex streams are lazy and share a fixed memory limit.
        void prepare(){
            if(hardware || count<=copies)return;
            int cap=Math.min(limit,Math.min(32000/rig.vertices,(MAX_VERTICES-allocated)/rig.vertices+
                (copies==1?0:copies)));
            int n=Math.min(cap,Integer.highestOneBit(count-1)<<1);
            if(n<=copies)return;
            int span=rig.vertices*STRIDE;
            float[] data=new float[n*span];
            rig.mesh.getVerticesBuffer().duplicate().position(0).get(data,0,span);
            for(int i=1;i<n;i++){
                System.arraycopy(data,0,data,i*span,span);
                for(int j=i*span+11;j<(i+1)*span;j+=STRIDE)data[j]+=2*i;
            }
            if(copies>1){
                stream.dispose();
                allocated-=copies*rig.vertices;
            }
            stream=UnitModels.stream(n*rig.vertices);
            stream.setVertices(data);
            allocated+=n*rig.vertices;
            copies=n;
        }
    }
    void add(Rig rig,float[] rows,Color team,float hit,float shield){
        Group g=groups.get(rig);
        if(g==null)groups.put(rig,g=new Group(rig));
        int offset=g.count*g.stride;
        if(offset==g.poses.length)g.poses=Arrays.copyOf(g.poses,offset*2);
        if(g.count++==0)active.add(g);
        float[] data=g.poses;
        data[offset]=team.r;data[offset+1]=team.g;data[offset+2]=team.b;
        data[offset+3]=hit;data[offset+4]=shield;
        System.arraycopy(rows,0,data,offset+8,g.stride-8);
    }
    void flush(SceneCamera camera){
        recording=false;
        if(active.isEmpty())return;
        try{
            shader.bind();
            Atmosphere.bind(camera,shader);
            shader.setUniformMatrix4("u_view",camera.combined.val);
            for(int i=0;i<active.size();i++){
                Group g=active.get(i);
                g.prepare();
                shader.setUniformi("u_stride",g.stride/4);
                g.stream.bind(shader);
                try{
                    for(int j=0;j<g.count;){
                        int n=Math.min(g.count-j,hardware?g.limit:g.copies);
                        System.arraycopy(g.poses,j*g.stride,staging,0,n*g.stride);
                        shader.setUniform4fv("u_rows[0]",staging,0,n*g.stride);
                        if(hardware)Core.gl30.glDrawArraysInstanced(Gl.triangles,0,g.rig.vertices,n);
                        else g.stream.render(shader,Gl.triangles,0,n*g.rig.vertices,false);
                        j+=n;calls++;instances+=n;
                    }
                }finally{g.stream.unbind(shader);}
            }
        }finally{
            for(int i=0;i<active.size();i++)active.get(i).count=0;
            active.clear();
        }
    }
    void dispose(){
        if(shader!=null)shader.dispose();
        shader=null;allocated=0;
        for(Group g:groups.values())if(g.copies>1)g.stream.dispose();
        groups.clear();active.clear();
    }
}
