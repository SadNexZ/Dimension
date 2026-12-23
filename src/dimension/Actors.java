package dimension;

import arc.graphics.*;
import arc.graphics.gl.Shader;
import arc.graphics.g3d.Camera3D;
import arc.math.Mathf;
import mindustry.gen.*;
import static mindustry.Vars.tilesize;

// Colored, oriented solids. Local +X is the nose, +Z is starboard.
class Actors extends Geometry {
    static final Color hull=Color.valueOf("dfeaf2"), metal=Color.valueOf("526880"),
        glass=Color.valueOf("172e46"), cyan=Color.valueOf("68faff"), exhaust=Color.valueOf("ffae44");
    float x,y,z,c,s,size;
    static float baseHeight(Unit u){
        if(u.type==null)return u.isFlying()?3.68f:.015f;
        if(u instanceof ElevationMoveUnit)return .22f+.24f*Mathf.clamp(u.elevation);
        return .018f+(u.type.flying || u.type.canBoost?3.6f*Mathf.clamp(u.elevation):0);
    }
    static float altitude(Unit u){
        if(u.type==null)return u.isFlying()?3.85f:.38f;
        float h=Mathf.clamp(u.hitSize/tilesize,.75f,7f);
        return baseHeight(u)+h*(u instanceof Mechc?.48f:u instanceof Legsc?.41f:u.type.naval?.17f:.24f);
    }
    void initMesh(Shader program){
        shader=program;
        mesh=new Mesh(false,CAP,0,new VertexAttribute(3,"a_pos"),new VertexAttribute(3,"a_rgb"));
    }
    @Override void begin(Camera3D cam){
        if(mesh==null){
            initMesh(new Shader(Atmosphere.VERT+"attribute vec3 a_pos;attribute vec3 a_rgb;uniform mat4 u_view;varying vec3 v_rgb;\n"+
                "void main(){v_site=a_pos.xz;v_rgb=a_rgb;gl_Position=u_view*vec4(a_pos,1.0);}",
                Atmosphere.FRAG+"varying vec3 v_rgb;\nvoid main(){gl_FragColor=air(vec4(v_rgb,1.0));}"));
        }
        used=0;
        shader.bind();
        Atmosphere.bind(cam,shader);
        shader.setUniformMatrix4("u_view",cam.combined.val);
    }
    @Override void flush(){
        if(used==0)return;
        shader.bind();
        mesh.setVertices(data,0,used);
        mesh.render(shader,Gl.triangles,0,used/6);
        used=0;
    }
    void pose(float px,float py,float pz,float angle,float scale){
        x=px;y=py;z=pz;c=Mathf.cosDeg(angle);s=Mathf.sinDeg(angle);size=scale;
    }
    final float[] corners=new float[24];
    static final int[] indices={4,5,6,4,6,7, 0,2,1,0,3,2, 0,1,5,0,5,4, 1,2,6,1,6,5, 2,3,7,2,7,6, 3,0,4,3,4,7};
    static final float[] light={1,.38f,.72f,.86f,.58f,.49f};
    void part(float dx,float dy,float dz,float length,float height,float width,float taper,Color tint){
        if(used+216>data.length)flush();
        for(int i=0;i<8;i++){
            boolean front=(i&3)==1||(i&3)==2;
            float f=dx+(front?.5f:-.5f)*length;
            float r=dz+((i&2)==0?-.5f:.5f)*width*(front?taper:1);
            corners[i*3]=x+size*(c*f+s*r);
            corners[i*3+1]=y+size*(dy+(i<4?-.5f:.5f)*height);
            corners[i*3+2]=z+size*(c*r-s*f);
        }
        for(int i=0;i<indices.length;i++){
            int j=indices[i]*3;
            float k=light[i/6];
            point(corners[j],corners[j+1],corners[j+2],tint.r*k,tint.g*k,tint.b*k);
        }
    }
    void craft(Color team,boolean pilot,boolean moving,boolean firing){
        part(.04f,0,0,1.12f,.24f,.47f,.18f,pilot?hull:team);
        part(.02f,.15f,0,.54f,.16f,.33f,.42f,glass);
        part(.08f,.24f,0,.31f,.04f,.22f,.38f,pilot?cyan:team);
        part(-.17f,-.04f,0,.52f,.12f,1.32f,.28f,metal);
        for(int i=-1;i<=1;i+=2){
            part(-.21f,0,i*.46f,.6f,.2f,.22f,.64f,team);
            part(.16f,-.02f,i*.32f,.45f,.1f,.1f,1,glass);
            if(firing)part(.41f,-.02f,i*.32f,.1f,.09f,.09f,.4f,exhaust);
            part(-.53f,0,i*.46f,.08f,.14f,.16f,1,cyan);
            if(moving)part(-.68f,0,i*.46f,.25f,.08f,.04f,3,cyan);
        }
    }
    void unit(Unit u,boolean self){
        pose(u.x/tilesize,altitude(u),-u.y/tilesize,u.rotation,Mathf.clamp(u.hitSize/tilesize,.83f,3.4f));
        silhouette(u,self);
    }
    void silhouette(Unit u,boolean self){
        if(u.isFlying()) craft(u.team.color,self,u.vel.len2()>.02f,u.isShooting);
        else{
            part(0,0,0,1,.33f,.8f,.85f,u.team.color);
            part(.07f,.22f,0,.6f,.24f,.55f,.78f,self?cyan:metal);
            part(.47f,.23f,0,.6f,.1f,.1f,1,hull);
        }
        if(self)reticle(u,size);
    }
    void reticle(Unit u,float span){
        float px=u.x/tilesize,pz=-u.y/tilesize;
        pose(px,baseHeight(u)+.045f,pz,0,Math.max(1f,span));
        for(int i=0;i<4;i++){
            c=Mathf.cosDeg(90*i);s=Mathf.sinDeg(90*i);
            part(.64f,0,0,.029f,.022f,.175f,1,cyan);
        }
    }
    void mining(Unit u){
        float ex=u.mineTile.x,ez=-u.mineTile.y;
        float px=u.x/tilesize,pz=-u.y/tilesize;
        float h=altitude(u), end=u.mineTile.block().isAir()?.06f:1.05f;
        int steps=Math.min(250,(int)(Mathf.dst(px,pz,ex,ez)*10+30));
        for(int j=0;j<=steps;j++){
            float k=(float)j/steps;
            pose(Mathf.lerp(px,ex,k),Mathf.lerp(h,end,k),Mathf.lerp(pz,ez,k),0,1);
            part(0,0,0,.072f,.072f,.072f,1,cyan);
        }
        part(0,0,0,.32f,.13f,.32f,1,exhaust);
    }
    void bullet(Bullet b){
        float h=b.owner instanceof Unit?altitude((Unit)b.owner):.78f;
        pose(b.x/tilesize,h,-b.y/tilesize,b.rotation(),1);
        part(-.16f,0,0,.48f,.084f,.12f,.5f,b.team.color);
        part(.08f,0,0,.16f,.13f,.13f,.5f,hull);
    }
}
