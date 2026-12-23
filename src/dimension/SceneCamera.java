package dimension;

import arc.graphics.g3d.Camera3D;
import arc.math.Mathf;
import mindustry.gen.Unit;

/** Visibility information shared by the solid, terrain and particle passes. */
final class SceneCamera extends Camera3D {
    final Atmosphere air=new Atmosphere();
    float centerX,centerZ,range=64;
    boolean active,cull=true,batch=true;
    int detail=1,effects=2;
    Unit hiddenPilot;
    void bounds(float x,float z,float radius){
        centerX=x;centerZ=z;range=radius;active=true;
    }
    boolean inRange(float x,float z,float pad){
        return Mathf.dst2(centerX,centerZ,x,z)<=(range+pad)*(range+pad);
    }
    boolean visible(float x,float y,float z,float w,float h){
        if(!active || !cull)return true;
        return inRange(x,z,w*1.415f) && frustum.containsBounds(x,y,z,w,h,w);
    }
    static boolean visible(Camera3D camera,float x,float y,float z,float w,float h){
        return !(camera instanceof SceneCamera cam) || cam.visible(x,y,z,w,h);
    }
    boolean detailed(float x,float z){
        if(detail>=2)return true;
        float limit=detail==0?13f:28f;
        return Mathf.dst2(x,z,position.x,position.z)+position.y*position.y<limit*limit;
    }
}
