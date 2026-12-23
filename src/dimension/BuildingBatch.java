package dimension;

import arc.Core;
import arc.graphics.*;
import arc.graphics.g3d.Camera3D;
import arc.graphics.gl.Shader;
import arc.math.geom.Mat3D;
import arc.util.Log;
import mindustry.gen.Building;
import java.nio.FloatBuffer;
import java.util.*;


// One geometry stream per rigid node, including the material selector.


final class BuildingBatch {
    static final int LIMIT=16, HW_LIMIT=32, FLOATS=28, STRIDE=11;
    static final int MAX_EXTRA_VERTICES=750000;
    static final String VERT=Atmosphere.VERT+Atmosphere.LIGHT+"""
        attribute vec4 a_point;
        attribute vec3 a_normal;
        attribute vec4 a_paint;
        uniform mat4 u_camera;
        uniform vec4 u_data[SLOTS];
        varying vec3 v_rgb;
        varying vec3 v_light;
        void main(){
            int i=INSTANCE*7;
            vec4 a=u_data[i],b=u_data[i+1],c=u_data[i+2];
            vec4 d=u_data[i+3],e=u_data[i+4],f=u_data[i+5];
            vec3 normal=normalize(d.xyz*a_normal.x+e.xyz*a_normal.y+f.xyz*a_normal.z);
            vec3 color=a_paint.rgb;
            if(a_paint.w>0.5 && u_data[i+6].w>0.5)color=vec3(d.w,e.w,f.w);
            if(a_paint.w>1.5 && (a_paint.w>2.5 || u_data[i+6].w>0.5))color=u_data[i+6].rgb;
            vec3 wp=a.xyz*a_point.x+b.xyz*a_point.y+c.xyz*a_point.z+vec3(a.w,b.w,c.w);
            v_rgb=color;
            v_light=sceneLight(normal,wp,1.0);
            v_site=wp.xz;
            gl_Position=u_camera*vec4(wp,1.0);
        }
        """;
    static final String FRAG=Atmosphere.FRAG+"""
        varying vec3 v_rgb;
        varying vec3 v_light;
        void main(){gl_FragColor=air(vec4(v_rgb*v_light,1.0));}
        """;
    private static final VertexAttribute[] attr={
        new VertexAttribute(4,"a_point"),new VertexAttribute(3,"a_normal"),new VertexAttribute(4,"a_paint")
    };
    private final IdentityHashMap<Models.Binding,IdentityHashMap<Glb.Node,Group>> cache=new IdentityHashMap<>();
    private final IdentityHashMap<Models.Binding,IdentityHashMap<Glb.Node,Group>> previewBelts=new IdentityHashMap<>();
    private final ArrayList<Group> active=new ArrayList<>();
    private final Mat3D normals=new Mat3D();
    private final Color accent=new Color();
    private final float[] packed=new float[HW_LIMIT*FLOATS];
    private Shader shader;
    boolean nativeInstances,disabled;
    int calls,instances,extraVertices;
    private boolean use;

    static boolean canInstance(){
        return Core.gl30!=null && (!Core.app.isDesktop() || Core.graphics.getGLVersion().atLeast(3,2));
    }
    static String vertexShader(boolean instanced){
        return VERT.replace("SLOTS",instanced?"224":"112")
            .replace("INSTANCE",instanced?"gl_InstanceID":"int(a_point.w)");
    }
    void begin(Camera3D camera){
        calls=instances=0;
        use=!disabled && (!(camera instanceof SceneCamera c) || c.batch);
        if(!use || shader!=null)return;
        nativeInstances=canInstance();
        if(nativeInstances){
            try{
                shader=new Shader(vertexShader(true),FRAG);
                return;
            }catch(RuntimeException e){
                Log.warn("Dimension: instancing fallback @",e.toString());
                nativeInstances=false;
            }
        }
        try{
            shader=new Shader(vertexShader(false),FRAG);
        }catch(RuntimeException e){
            Log.warn("Dimension: material batching unavailable @",e.toString());
            use=false;disabled=true;
        }
    }

    final class Group {
        final Models.Binding binding;
        final Glb.Node node;
        final boolean showSignals;
        Glb.Part colorPart;
        int vertices,copies,count;
        boolean supported=true;
        float[] poses=new float[2*FLOATS];
        Mesh mesh;
        Group(Models.Binding b,Glb.Node n,boolean showSignals){
            binding=b;node=n;
            this.showSignals=showSignals;
            if(n==b.display || (b.indicator!=Models.Indicator.none?1:0)
                +(b.item.isEmpty()?0:1)+(b.liquid.isEmpty()?0:1)>1)supported=false;
            for(var p:n.parts){
                if(p.texture!=null)supported=false;
                if(Models.role(b,p.name)>1)colorPart=p;
                if(showSignals || !Models.omit(b,n,p))vertices+=p.count;
            }
            if(vertices==0)supported=false;
        }

        void append(Building build){
            int off=count*FLOATS;
            if(off==poses.length)poses=Arrays.copyOf(poses,off*2);
            var m=node.world.val;
            var v=node.uniform?m:normals.set(node.world).inv().tra().val;
            Color team=build==null || build.team==null?Color.white:build.team.color;
            if(colorPart!=null)Models.accent(binding,build,colorPart,accent);
            for(int i=0;i<3;i++){
                int k=i*4;
                poses[off+k]=m[k];poses[off+k+1]=m[k+1];poses[off+k+2]=m[k+2];poses[off+k+3]=m[12+i];
                poses[off+k+12]=v[k];poses[off+k+13]=v[k+1];poses[off+k+14]=v[k+2];
            }
            poses[off+15]=team.r;poses[off+19]=team.g;poses[off+23]=team.b;
            poses[off+24]=accent.r;poses[off+25]=accent.g;poses[off+26]=accent.b;
            poses[off+27]=build==null?0:1;
            if(count++==0)active.add(this);
        }
        void makeMesh(){
            // ES2 uses a static, bounded strip of copies with an instance number
            // in position.w. No per-frame vertex upload on either backend.
            int target=1;
            if(!nativeInstances && count>1){
                int budget=Math.max(0,MAX_EXTRA_VERTICES-extraVertices);
                target=Math.min(LIMIT,Math.min(Math.max(1,20000/vertices),
                    Math.min(Integer.highestOneBit(count-1)<<1,Math.max(1,copies)+budget/vertices)));
            }
            if(mesh!=null && copies>=target)return;
            int span=vertices*STRIDE;
            float[] data=new float[span*target];
            int k=0;
            for(var p:node.parts){
                if(!showSignals && Models.omit(binding,node,p))continue;
                FloatBuffer v=p.mesh.getVerticesBuffer();
                float role=Models.role(binding,p.name);
                for(int j=0;j<p.count*8;j+=8){
                    data[k++]=v.get(j);data[k++]=v.get(j+1);data[k++]=v.get(j+2);data[k++]=0;
                    data[k++]=v.get(j+5);data[k++]=v.get(j+6);data[k++]=v.get(j+7);
                    data[k++]=p.rgba[0];data[k++]=p.rgba[1];data[k++]=p.rgba[2];data[k++]=role;
                }
            }
            for(int i=1;i<target;i++){
                System.arraycopy(data,0,data,i*span,span);
                for(int j=i*span+3;j<(i+1)*span;j+=STRIDE)data[j]=i;
            }
            if(mesh!=null)mesh.dispose();
            mesh=new Mesh(true,target*vertices,0,attr);
            mesh.setVertices(data);
            extraVertices+=(target-Math.max(1,copies))*vertices;
            copies=target;
        }
    }

    boolean add(Models.Binding binding,Building build,Glb.Node node,boolean showSignals){
        if(!use)return false;
        var groups=(showSignals?previewBelts:cache).computeIfAbsent(binding,k->new IdentityHashMap<>());
        Group g=groups.get(node);
        if(g==null)groups.put(node,g=new Group(binding,node,showSignals));
        if(!g.supported)return false;
        g.append(build);
        return true;
    }

    boolean pending(){return !active.isEmpty();}
    void draw(Camera3D camera){
        if(active.isEmpty())return;
        shader.bind();
        Atmosphere.bind(camera,shader);
        shader.setUniformMatrix4("u_camera",camera.combined.val);
        drawGroups(shader);
    }
    // The preview uses the same cached vertex streams and its own material shader.
    void drawGroups(Shader shader){
        for(int i=0;i<active.size();i++){
            Group g=active.get(i);
            g.makeMesh();
            g.mesh.bind(shader);
            try{
                for(int base=0;base<g.count;){
                    int n=Math.min(g.count-base,nativeInstances?HW_LIMIT:g.copies);
                    System.arraycopy(g.poses,base*FLOATS,packed,0,n*FLOATS);
                    shader.setUniform4fv("u_data[0]",packed,0,n*FLOATS);
                    if(nativeInstances)Core.gl30.glDrawArraysInstanced(Gl.triangles,0,g.vertices,n);
                    else g.mesh.render(shader,Gl.triangles,0,n*g.vertices,false);
                    base+=n;
                    calls++;instances+=n;
                }
            }finally{g.mesh.unbind(shader);}
        }
    }
    void clear(){
        for(int i=0;i<active.size();i++)active.get(i).count=0;
        active.clear();
    }
    void dispose(){
        clear();
        for(var map:List.of(cache,previewBelts)){
            for(var groups:map.values())for(var g:groups.values())if(g.mesh!=null)g.mesh.dispose();
            map.clear();
        }
        extraVertices=0;
        if(shader!=null)shader.dispose();
        shader=null;
    }
}
