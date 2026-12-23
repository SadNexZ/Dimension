package dimension;

import arc.graphics.*;
import arc.graphics.g2d.Draw;
import arc.graphics.g3d.Camera3D;
import arc.graphics.gl.Shader;
import arc.math.Mathf;
import arc.math.geom.Vec3;
import java.util.Arrays;
import java.util.Comparator;


class EffectMesh {
    static final int CAP=65536, BATCH=4096, QUAD=28;
    static final String VERT=Atmosphere.VERT+"""
        attribute vec3 a_pos;
        attribute vec2 a_uv;
        attribute vec4 a_color,a_mix;
        uniform mat4 u_cam;
        varying vec2 uv;
        varying vec4 pigment,tint;
        void main(){
            uv=a_uv;
            pigment=a_color;
            tint=a_mix;
            pigment.a*=255.0/254.0;
            tint.a*=255.0/254.0;
            v_site=a_pos.xz;
            gl_Position=u_cam*vec4(a_pos,1.0);
        }
        """;
    static final String FRAG=Atmosphere.FRAG+"""
        uniform sampler2D u_tex;
        varying vec2 uv;
        varying vec4 pigment,tint;
        void main(){
            vec4 texel=texture2D(u_tex,uv);
            vec3 rgb=mix(texel.rgb,tint.rgb,tint.a);
            gl_FragColor=vec4(rgb,texel.a*(1.0-obscured()))*pigment;
        }
        """;
    private static final class Run {
        Texture tex;
        Blending blend;
        float layer;
        int offset,count;
    }
    private static final Comparator<Run> ORDER=Comparator.comparingDouble(r->r.layer);
    private Run[] runs=new Run[128];
    private int count;
    private float[] data=new float[QUAD*2048];
    private final float[] buffer=new float[QUAD*BATCH];
    int used,dropped,lastQuads,drawCalls;
    Texture halo,solid;
    private Mesh mesh;
    private Shader shader;
    final Vec3 right=new Vec3(),up=new Vec3(),direction=new Vec3();

    void clear(){
        for(int i=0;i<count;i++)runs[i].tex=null;
        count=used=dropped=0;
    }
    void axes(Camera3D camera){
        direction.set(camera.direction);
        right.set(direction).crs(camera.up).nor();
        up.set(right).crs(direction).nor();
    }
    void prepare(){
        if(mesh!=null)return;
        shader=new Shader(VERT,FRAG);
        mesh=new Mesh(false,BATCH*4,BATCH*6,new VertexAttribute(3,"a_pos"),
            new VertexAttribute(4,Gl.unsignedByte,true,"a_color"),new VertexAttribute(2,"a_uv"),
            new VertexAttribute(4,Gl.unsignedByte,true,"a_mix"));
        short[] indices=new short[BATCH*6];
        for(int q=0,i=0;q<BATCH;q++){
            short v=(short)(q*4);
            indices[i++]=v;indices[i++]=(short)(v+1);indices[i++]=(short)(v+2);
            indices[i++]=(short)(v+2);indices[i++]=(short)(v+3);indices[i++]=v;
        }
        mesh.setIndices(indices);
        Pixmap p=new Pixmap(64,64);
        try{
            p.fill(0xffffffff);solid=new Texture(p);
            for(int y=0;y<64;y++)for(int x=0;x<64;x++){
                float amount=Mathf.clamp(1f-Mathf.dst(31.5f,31.5f,x,y)/31f);
                p.set(x,y,0xffffff00|(int)(amount*amount*255));
            }
            halo=new Texture(p);
            halo.setFilter(Texture.TextureFilter.linear);
        }finally{p.dispose();}
    }
    boolean quad(Texture tex,Blending blend,float layer){
        if(used>=CAP*QUAD){dropped++;return false;}
        if(used==data.length)data=Arrays.copyOf(data,Math.min(CAP*QUAD,data.length*2));
        Run r=count==0?null:runs[count-1];
        if(r==null || r.tex!=tex || r.blend!=blend || r.layer!=layer){
            if(count==runs.length)runs=Arrays.copyOf(runs,count*2);
            if(runs[count]==null)runs[count]=new Run();
            r=runs[count++];
            r.tex=tex;r.blend=blend;r.layer=layer;r.offset=used;r.count=0;
        }
        r.count+=QUAD;
        return true;
    }
    void vertex(float x,float y,float z,float color,float u,float v,float mix){
        data[used++]=x;data[used++]=y;data[used++]=z;data[used++]=color;
        data[used++]=u;data[used++]=v;data[used++]=mix;
    }
    void dot(float x,float y,float z,float color){
        vertex(x,y,z,color,.5f,.5f,0);
    }
    static float pack(Color color,float alpha){
        return Color.toFloatBits(color.r,color.g,color.b,Mathf.clamp(alpha));
    }
    void glow(float x,float y,float z,float size,Color color,float alpha){
        if(alpha<.005f || size<=.001f || !quad(halo,Blending.additive,111.5f))return;
        float c=pack(color,alpha);
        for(int i=0;i<4;i++){
            int u=i>=2?1:0,v=i==1 || i==2?1:0;
            float dx=(u*2-1)*size,dy=(v*2-1)*size;
            vertex(x+right.x*dx+up.x*dy,y+right.y*dx+up.y*dy,z+right.z*dx+up.z*dy,c,u,v,0);
        }
    }
    void shadow(float x,float y,float z,float rx,float rz){
        if(!quad(halo,Blending.normal,8))return;
        float c=Color.toFloatBits(.025f,.03f,.05f,.69f);
        vertex(x-rx,y,z-rz,c,0,0,0);vertex(x-rx,y,z+rz,c,0,1,0);
        vertex(x+rx,y,z+rz,c,1,1,0);vertex(x+rx,y,z-rz,c,1,0,0);
    }
    // A ribbon is perpendicular to both the sight line and its own centreline.
    void beam(float ax,float ay,float az,float bx,float by,float bz,float w,float end,float ca,float cb){
        float x=bx-ax,y=by-ay,z=bz-az;
        float rx=direction.y*z-direction.z*y,ry=direction.z*x-direction.x*z,rz=direction.x*y-direction.y*x;
        float len=Mathf.sqrt(rx*rx+ry*ry+rz*rz);
        if(len<.00001f || !quad(solid,Blending.additive,111.3f))return;
        rx/=len;ry/=len;rz/=len;
        dot(ax-rx*w,ay-ry*w,az-rz*w,ca);dot(ax+rx*w,ay+ry*w,az+rz*w,ca);
        dot(bx+rx*end,by+ry*end,bz+rz*end,cb);dot(bx-rx*end,by-ry*end,bz-rz*end,cb);
    }

    private void upload(int size,Texture tex,Blending blend){
        if(size==0 || tex==null || tex.isDisposed())return;
        blend.apply();
        tex.bind(0);
        mesh.setVertices(buffer,0,size);
        mesh.render(shader,Gl.triangles,0,size/QUAD*6);
        drawCalls++;
    }
    void render(Camera3D cam){
        lastQuads=used/QUAD;
        drawCalls=0;
        if(count==0)return;
        prepare();
        Arrays.sort(runs,0,count,ORDER);
        boolean blend=Gl.isEnabled(Gl.blend);
        Gl.depthMask(false);Gl.depthFunc(Gl.lequal);
        try{
            shader.bind();
            Atmosphere.bind(cam,shader);
            shader.setUniformMatrix4("u_cam",cam.combined.val);
            shader.setUniformi("u_tex",0);
            Texture texture=null;
            Blending mode=null;
            int size=0;
            for(int i=0;i<count;i++){
                Run r=runs[i];
                if(r.tex!=texture || r.blend!=mode){
                    upload(size,texture,mode);size=0;texture=r.tex;mode=r.blend;
                }
                for(int at=r.offset,left=r.count;left>0;){
                    int n=Math.min(left,buffer.length-size);
                    System.arraycopy(data,at,buffer,size,n);
                    at+=n;left-=n;size+=n;
                    if(size==buffer.length){upload(size,texture,mode);size=0;}
                }
            }
            upload(size,texture,mode);
        }finally{
            Gl.depthMask(true);Gl.depthFunc(Gl.less);
            if(blend)Draw.getBlend().apply();
            else Gl.disable(Gl.blend);
        }
    }
    void dispose(){
        if(mesh!=null)mesh.dispose();
        if(shader!=null)shader.dispose();
        if(solid!=null)solid.dispose();
        if(halo!=null)halo.dispose();
        mesh=null;shader=null;solid=halo=null;
        clear();
    }
}
