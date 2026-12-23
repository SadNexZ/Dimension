package dimension;

import arc.graphics.*;
import arc.graphics.g2d.TextureRegion;
import arc.graphics.g3d.Camera3D;
import arc.graphics.gl.Shader;
// base batch for floor and nonmodel
class Geometry {
    static final int CAP=24576;
    final float[] data=new float[CAP*6];
    int used;
    Mesh mesh;
    Shader shader;
    Texture texture;
    static final String VERT = Atmosphere.VERT+
        "attribute vec3 a_pos; attribute vec2 a_uv; attribute float a_light;\n"+
        "uniform mat4 u_view; varying vec2 v_uv; varying float v_light;\n"+
        "void main(){v_site=a_pos.xz;v_uv=a_uv;v_light=a_light;gl_Position=u_view*vec4(a_pos,1.0);}";
    static final String FRAG = Atmosphere.FRAG+
        "uniform sampler2D u_tex; varying vec2 v_uv; varying float v_light;\n"+
        "void main(){vec4 c=texture2D(u_tex,v_uv); if(v_light<0.0){gl_FragColor=air(c);return;}"+
        "vec3 base=mix(vec3(0.22,0.235,0.26),c.rgb,c.a);gl_FragColor=air(vec4(base*abs(v_light),1.0));}";
    void begin(Camera3D camera){
        if(mesh==null){
            shader=new Shader(VERT,FRAG);
            mesh=new Mesh(false,CAP,0,new VertexAttribute(3,"a_pos"),new VertexAttribute(2,"a_uv"),new VertexAttribute(1,"a_light"));
        }
        used=0;
        shader.bind();
        Atmosphere.bind(camera,shader);
        shader.setUniformMatrix4("u_view",camera.combined.val);
        shader.setUniformi("u_tex",0);
    }
    void flush(){
        if(used==0) return;
        texture.bind(0);
        mesh.setVertices(data,0,used);
        mesh.render(shader,Gl.triangles,0,used/6);
        used=0;
    }
    void point(float x,float y,float z,float u,float v,float shade){
        data[used++]=x; data[used++]=y; data[used++]=z;
        data[used++]=u; data[used++]=v; data[used++]=shade;
    }

    void face(float ax,float y,float az,float bx,float bz,float dy,float dz,TextureRegion r,float shade){
        if(texture!=r.texture || used+36>data.length) flush();
        texture=r.texture;
        point(ax,y,az,r.u,r.v2,shade);
        point(bx,y,bz,r.u2,r.v2,shade);
        point(bx,y+dy,bz+dz,r.u2,r.v,shade);
        point(ax,y,az,r.u,r.v2,shade);
        point(bx,y+dy,bz+dz,r.u2,r.v,shade);
        point(ax,y+dy,az+dz,r.u,r.v,shade);
    }
    void top(float x,float y,float z,float n,TextureRegion r,float light){
        float h=n*.5f;
        face(x-h,y,z+h,x+h,z+h,0,-n,r,light);
    }
    void cube(float x,float z,float n,TextureRegion r){
        float h=n*.5f, l=x-h, b=x+h, f=z+h, a=z-h;
        top(x,n,z,n,r,1);
        face(l,0,f,b,f,n,0,r,.81f);
        face(b,0,f,b,a,n,0,r,.56f);
        face(b,0,a,l,a,n,0,r,.64f);
        face(l,0,a,l,f,n,0,r,.9f);
        top(x,0,z,n,r,.4f);
    }
    void dispose(){
        if(mesh!=null) mesh.dispose();
        if(shader!=null) shader.dispose();
    }
}
