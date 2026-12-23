package dimension;

import arc.files.Fi;
import arc.graphics.*;
import arc.graphics.g3d.Camera3D;
import arc.graphics.gl.Shader;
import arc.math.Mathf;
import arc.math.geom.*;
import arc.util.Log;
import arc.util.serialization.Jval;
import mindustry.gen.*;
import java.util.*;
import static mindustry.Vars.tilesize;

/** A single static GPU mesh per type. Three transform rows per articulated part.
 * The same meshes serve the world, the player and the payload deck. */
final class UnitModels {
    static final int MAX_NODES=32, STRIDE=12;
    static final String VERT=Atmosphere.VERT+Atmosphere.LIGHT+"""
        attribute vec3 a_pos,a_normal,a_color,a_part;
        uniform mat4 u_view;
        #ifdef GROUP_SIZE
        uniform vec4 u_rows[GROUP_SIZE];
        uniform int u_stride;
        #else
        uniform vec4 u_rows[96];
        uniform vec3 u_team;
        uniform vec2 u_flash;
        #endif
        varying vec3 v_color;
        void main(){
            int i=int(a_part.x);
            float glow=a_part.z;
            #ifdef GROUP_SIZE
            #ifdef HARDWARE
            int instance=gl_InstanceID;
            #else
            int instance=int(floor(glow*0.5));
            glow-=float(instance)*2.0;
            #endif
            int offset=instance*u_stride;
            vec4 tint=u_rows[offset];
            vec3 u_team=tint.rgb;
            vec2 u_flash=vec2(tint.a,u_rows[offset+1].x);
            i+=offset+2;
            #endif
            vec4 r0=u_rows[i],r1=u_rows[i+1],r2=u_rows[i+2];
            vec4 p=vec4(a_pos,1.0);
            vec3 q=vec3(dot(r0,p),dot(r1,p),dot(r2,p));
            vec3 n=normalize(vec3(dot(r0.xyz,a_normal),dot(r1.xyz,a_normal),dot(r2.xyz,a_normal)));
            vec3 lit=sceneLight(n,q,0.0);
            vec3 pigment=a_color;
            if(a_part.y>0.5) pigment=u_team;
            if(a_part.y>1.5) pigment=u_team*vec3(0.92,0.72,0.68);
            if(a_part.y>2.5) pigment=mix(u_team,vec3(1.0),0.42);
            vec3 paint=pigment*mix(lit,max(vec3(0.86),lit),glow);
            paint=mix(paint,vec3(1.0),u_flash.x);
            v_color=mix(paint,u_team,u_flash.y);
            v_site=q.xz;
            gl_Position=u_view*vec4(q,1.0);
        }
        """;
    static final String FRAG=Atmosphere.FRAG+"""
        varying vec3 v_color;
        void main(){gl_FragColor=air(vec4(v_color,1.0));}
        """;
    static final class Bone {
        final String role;
        final Mat3D bind;
        final int index;
        final float length;
        Bone(Glb.Node node,Jval joints){
            String key=node.name;
            int k=key.length();
            while(k>0 && Character.isDigit(key.charAt(k-1)))k--;
            role=key.substring(0,k);
            index=k==key.length()?-1:Integer.parseInt(key.substring(k));
            bind=new Mat3D().set(node.world);
            length=joints==null?0:joints.getFloat(key,0);
            Glb.require(Float.isFinite(length) && length>=0 && index<128,"joint");
        }
    }

    static final class Rig {
        final String name,kind;
        final float width,length,span,height,reach,kneeHeight,ankleHeight;
        final Bone[] bones;
        final Mesh mesh;
        final int vertices;
        Rig(Glb g,Jval spec){
            name=spec.getString("name");
            kind=spec.getString("kind","custom");
            width=spec.getFloat("width",g.span);
            length=spec.getFloat("length",g.span);
            span=Math.max(width,length);
            height=g.maxY;
            reach=g.span;
            Glb.require(width>0 && length>0 && span<=32 && g.span<=64 && height<=32 && g.minY>=-4,"dimensions");
            vertices=g.vertices;
            Glb.require(vertices>0 && vertices<=180000 && g.nodes.size()<=MAX_NODES,"unit complexity");
            bones=new Bone[g.nodes.size()];
            float[] data=new float[STRIDE*vertices];
            float knee=height*.75f,ankle=height*.092f;
            int o=0;
            for(int i=0;i<bones.length;i++){
                var node=g.nodes.get(i);
                bones[i]=new Bone(node,spec.get("joints"));
                // A shin starts at the knee and ends at local +X = length.
                // Keep the stance authored in Blender independent of weapon height.
                Bone bone=bones[i];
                if(bone.index==0 && bone.role.equals("Shin") && bone.length>.00001f){
                    float[] m=bone.bind.val;
                    float end=m[13]+m[1]*bone.length;
                    if(end>=0 && m[13]>end){
                        knee=m[13];
                        ankle=end;
                    }
                }
                if(node.parts==null)continue;
                for(var p:node.parts){
                    float[] v=p.batchVertices;
                    int tint=switch(p.name){
                        case "TeamColor" -> 1;
                        case "CellShade" -> 2;
                        case "CellLight" -> 3;
                        default -> 0;
                    };
                    float luminosity=switch(p.name){
                        case "TeamColor","CellLight","Heat","Spore","Regen","Ion","Ice","Phase","Lava" -> 1;
                        default -> 0;
                    };
                    Glb.require(o+(long)p.count*STRIDE<=data.length,"shared primitives");
                    for(int j=0;j<v.length;j+=8){
                        data[o++]=v[j];data[o++]=v[j+1];data[o++]=v[j+2];
                        data[o++]=v[j+5];data[o++]=v[j+6];data[o++]=v[j+7];
                        data[o++]=p.rgba[0];data[o++]=p.rgba[1];data[o++]=p.rgba[2];
                        data[o++]=i*3;data[o++]=tint;data[o++]=luminosity;
                    }
                }
            }
            kneeHeight=knee;
            ankleHeight=ankle;
            Glb.require(o==data.length,"unused primitives");
            mesh=stream(vertices);
            try{mesh.setVertices(data);}catch(RuntimeException ex){mesh.dispose();throw ex;}
        }
    }

    static Mesh stream(int vertices){
        return new Mesh(true,vertices,0,new VertexAttribute(3,"a_pos"),new VertexAttribute(3,"a_normal"),
            new VertexAttribute(3,"a_color"),new VertexAttribute(3,"a_part"));
    }
    final UnitBatch batch=new UnitBatch();
    final Map<String,Rig> rigs=new LinkedHashMap<>();
    final Mat3D root=new Mat3D(),pose=new Mat3D();
    final Vec2 socket=new Vec2();
    final float[] rows=new float[MAX_NODES*12];
    Shader shader;
    void read(Fi dir,String manifest){
        dir=ModelPack.open(dir);
        Glb.require(manifest.matches("[A-Za-z0-9_-]+[.]json"),"unit manifest");
        Fi file=dir.child(manifest);
        Glb.require(file.exists() && file.length()<=1048576,"missing or oversized unit manifest");
        Jval doc=Jval.read(file.readString());
        Glb.require(doc.getInt("version",0)==1,"unit manifest version");
        for(var spec:doc.get("units").asArray()){
            String name=spec.getString("name","");
            try{
                Glb.require(name.matches("[A-Za-z0-9_-]+") && rigs.size()<512,"unit name");
                Fi src=dir.child("units").child(name+".glb");
                Glb.require(src.exists() && src.length()<=8388608,"missing or oversized GLB");
                if(shader==null)shader=new Shader(VERT,FRAG);
                Glb glb=new Glb(src.readBytes(),true);
                try{
                    Rig old=rigs.put(name,new Rig(glb,spec));
                    if(old!=null)old.mesh.dispose();
                }finally{glb.dispose();}
            }catch(RuntimeException ex){Log.warn("Dimension unit @: @",name,ex.toString());}
        }
    }
    void dispose(){
        batch.dispose();
        for(Rig r:rigs.values())r.mesh.dispose();
        rigs.clear();
        if(shader!=null)shader.dispose();
        shader=null;
    }
    Rig get(Unit u){return u==null || u.type==null?null:rigs.get(u.type.name);}

    // Each row is a dot product with a local homogeneous vertex. No per-frame buffers.
    void rows(int index,Mat3D transform){
        float[] m=transform.val;
        int j=index*12;
        for(int i=0;i<3;i++){
            rows[j++]=m[i];rows[j++]=m[4+i];rows[j++]=m[8+i];rows[j++]=m[12+i];
        }
    }
    void rod(float x,float y,float z,float tx,float ty,float tz,float length){
        float dx=tx-x,dy=ty-y,dz=tz-z,flat=Mathf.sqrt(dx*dx+dz*dz);
        float len=Mathf.sqrt(flat*flat+dy*dy);
        float a=flat>.0001f?dx/flat:1, b=flat>.0001f?dz/flat:0;
        float c=flat/Math.max(.0001f,len),s=dy/Math.max(.0001f,len);
        float[] m=pose.idt().val;
        m[0]=dx/length; m[1]=dy/length;m[2]=dz/length;
        m[4]=-a*s;m[5]=c;m[6]=-b*s;
        m[8]=-b;m[10]=a;
        m[12]=x;m[13]=y;m[14]=z;
    }
    boolean leg(Bone bone,Unit unit,Rig rig,float floor){
        int i=bone.index;
        if(!(unit instanceof Legsc walker) || i<0 || walker.legs()==null || i>=walker.legs().length)return false;
        var leg=walker.legs()[i];
        if(leg==null || leg.base==null || leg.joint==null || leg.base.dst2(unit.x,unit.y)>Mathf.sqr(unit.type.legLength*2.7f+unit.hitSize))return false;
        float x=leg.base.x/tilesize,z=-leg.base.y/tilesize,mx=leg.joint.x/tilesize,mz=-leg.joint.y/tilesize;
        float step=leg.moving?Mathf.sin(Mathf.clamp(leg.stage)*Mathf.pi)*rig.kneeHeight*.43f:0;
        float knee=floor+rig.kneeHeight+step*.45f;
        if(bone.role.equals("Foot")){
            walker.legOffset(socket,i);
            float dx=leg.base.x-unit.x-socket.x,dy=leg.base.y-unit.y-socket.y;
            float angle=dx*dx+dy*dy>.00001f?Mathf.angle(dx,dy):walker.legAngle(i);
            pose.setToTranslation(x,floor+step,z).rotate(0,1,0,angle);
        }else if(bone.length<=.00001f)return false;
        else if(bone.role.equals("Thigh")){
            walker.legOffset(socket,i);
            rod((unit.x+socket.x)/tilesize,floor+bone.bind.val[13],-(unit.y+socket.y)/tilesize,mx,knee,mz,bone.length);
        }else{
            rod(mx,knee,mz,x,floor+step+rig.ankleHeight,z,bone.length);
        }
        return true;
    }
    void animate(Bone bone,Unit unit,Rig rig,float floor){
        int n=bone.index;
        float[] m=bone.bind.val;
        pose.set(root);
        switch(bone.role){
            case "Weapon" -> {
                if(unit.mounts!=null && n>=0 && n<unit.mounts.length && unit.mounts[n]!=null){
                    var mount=unit.mounts[n];
                    var w=mount.weapon;
                    float recoil=Mathf.pow(Mathf.clamp(mount.recoil),w.recoilPow)*w.recoil/tilesize;
                    pose.translate(m[12],m[13],m[14]).rotate(0,1,0,w.rotate?mount.rotation:w.baseRotation)
                        .translate(-recoil,0,0);
                    return;
                }
            }
            case "Boot" -> {
                if(unit instanceof Mechc mech && unit.type.mechStride>0){
                    float t=mech.walkTime()/(4*unit.type.mechStride)*(2*Mathf.pi)+(n==0?0:Mathf.pi);
                    float stride=(1f-Mathf.clamp(unit.elevation))*Math.min(unit.type.mechStride/tilesize,rig.span*.22f);
                    pose.rotate(0,1,0,mech.baseRotation()-unit.rotation)
                        .translate(stride*Mathf.sin(t),.27f*stride*Math.max(0,Mathf.cos(t)),0);
                }
            }
            case "Thigh","Shin","Foot" -> {
                if(leg(bone,unit,rig,floor))return;
            }
            case "Treads" -> {
                if(unit instanceof Tankc tank)pose.translate(((tank.treadTime()*.25f)%1f-.5f)*rig.length*.072f,0,0);
            }
            case "Segment" -> {
                if(unit instanceof Crawlc crawler){
                    float t=(float)n/Math.max(1,unit.type.segments-1);
                    float wave=Mathf.sin(crawler.crawlTime()/Math.max(.001f,unit.type.segmentScl)+n*unit.type.segmentPhase);
                    pose.rotate(0,1,0,Mathf.slerp(unit.rotation,crawler.segmentRot(),t)-unit.rotation)
                        .translate(wave*.015f*rig.length,0,wave*rig.width*.041f);
                }
            }
        }
        pose.mul(bone.bind);
    }
    void draw(Camera3D camera,Rig rig,Unit unit,Color team,float x,float y,float z,float heading,float scale,boolean animate,boolean chassisOnly){
        root.setToTranslation(x,y,z).rotate(0,1,0,heading).scale(scale,scale,scale);
        for(int i=0;i<rig.bones.length;i++){
            Bone b=rig.bones[i];
            if(chassisOnly && (b.role.equals("Foot") || b.role.equals("Thigh") || b.role.equals("Shin"))){
                // Assembly view, like the unit's build icon.
                pose.setToTranslation(0,-100,0);
            }else if(animate && unit!=null)animate(b,unit,rig,y);
            else pose.set(root).mul(b.bind);
            rows(i,pose);
        }
        float hit=unit==null?0:Mathf.clamp(unit.hitTime)*.64f;
        float shield=unit==null?0:Mathf.clamp(unit.shieldAlpha)*.25f;
        if(batch.accepts()){
            batch.add(rig,rows,team,hit,shield);
            return;
        }
        shader.bind();
        Atmosphere.bind(camera,shader);
        shader.setUniformMatrix4("u_view",camera.combined.val);
        shader.setUniform4fv("u_rows[0]",rows,0,rig.bones.length*12);
        shader.setUniformf("u_team",team.r,team.g,team.b);
        shader.setUniformf("u_flash",hit,shield);
        rig.mesh.render(shader,Gl.triangles,0,rig.vertices);
    }
    boolean draw(Camera3D cam,Unit u){
        Rig rig=get(u);
        if(rig==null)return false;
        if(cam.frustum.containsSphere(u.x/tilesize,Actors.altitude(u),-u.y/tilesize,rig.reach))
            draw(cam,rig,u,u.team.color,u.x/tilesize,Actors.baseHeight(u),-u.y/tilesize,u.rotation,1,true,false);
        return true;
    }
    boolean payload(Camera3D cam,Unit u,float x,float y,float z,float yaw,float span){
        Rig rig=get(u);
        if(rig==null)return false;
        draw(cam,rig,u,u.team.color,x,y,z,yaw,span/rig.span,false,true);
        return true;
    }
}
