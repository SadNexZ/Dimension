package dimension;

import arc.graphics.*;
import arc.graphics.gl.Shader;
import arc.math.Mathf;
import arc.math.Rand;
import arc.math.geom.Mat3D;
import arc.math.geom.Vec3;
import arc.util.Time;

/** Two draws when the sky is in view. Neither pass depends on the player's coordinates. */
final class CelestialSky {
    private final Mat3D rotation=new Mat3D();
    private final Vec3 right=new Vec3(),planetAxis=new Vec3();
    private Shader background,surface;
    private Texture field;
    private Mesh bodies;
    private boolean hot;

    private static void body(Shader shader,String name,SkyMesh.Body body){
        Vec3 a=body.axis();
        shader.setUniformf(name,a.x,a.y,a.z,body.radius());
    }
    private void bind(Shader shader,float clock,int mode,float eclipse){
        shader.bind();
        shader.setUniformi("u_field",0);
        shader.setUniformf("u_sky",clock,mode==2?1f:0f,hot?1f:0f);
        shader.setUniformf("u_eclipse",planetAxis.x,planetAxis.y,planetAxis.z,eclipse);
        body(shader,"u_sun",SkyMesh.sun);
    }
    void draw(SceneCamera cam,Mesh triangle,int mode,boolean showHot,float eclipse){
        if(background==null)background=new Shader(SkyShader.BACK_VERTEX,SkyShader.BACK_FRAGMENT);
        if(surface==null)surface=new Shader(SkyShader.BODY_VERTEX,SkyShader.BODY_FRAGMENT);
        if(field==null)field=texture();
        if(bodies==null || hot!=showHot){
            if(bodies!=null)bodies.dispose();
            bodies=null;
            hot=showHot;
            bodies=SkyMesh.create(hot);
        }
        float ec=Mathf.clamp(eclipse);
        if(ec<=.0001f)planetAxis.set(SkyMesh.planet.axis());
        else planetAxis.set(SkyMesh.planet.axis()).lerp(SkyMesh.sun.axis(),ec).nor();
        // The inverse diagonal of the actual camera projection includes FOV and aspect.
        float x=1f/cam.projection.val[Mat3D.M00],y=1f/cam.projection.val[Mat3D.M11];
        float clock=(Time.time%60000f)/60000f;
        field.bind(0);
        bind(background,clock,mode,ec);
        cam.air.horizon(background);
        background.setUniformf("u_forward",cam.direction);
        background.setUniformf("u_right",right.set(cam.direction).crs(cam.up).nor().scl(x));
        background.setUniformf("u_up",cam.up.x*y,cam.up.y*y,cam.up.z*y);
        background.setUniformf("u_planet",planetAxis.x,planetAxis.y,planetAxis.z,SkyMesh.planet.radius());
        body(background,"u_moon",SkyMesh.moon);
        triangle.render(background,Gl.triangles,0,3);

        rotation.setToLookAt(cam.direction,cam.up).mulLeft(cam.projection);
        bind(surface,clock,mode,ec);
        surface.setUniformMatrix4("u_view",rotation.val);
        Gl.enable(Gl.depthTest);
        Gl.depthFunc(Gl.less);
        try{
            bodies.render(surface,Gl.triangles,0,bodies.getNumIndices());
        }finally{
            // The world owns the full depth range, including the terrain and translucent effects.
            Gl.clear(Gl.depthBufferBit);
            Gl.disable(Gl.depthTest);
        }
    }

    private static final int SIZE=256;
    private static float smooth(float u){return u*u*(3-2*u);}
    /** A periodic noise field in R/G and two populations of stars in B/A. */
    private static float[] noise(Rand random){
        float[] out=new float[SIZE*SIZE],grid=new float[SIZE*SIZE];
        float weight=.58f;
        for(int n=8;n<=SIZE;n*=2){
            for(int i=0;i<n*n;i++)grid[i]=random.range(1f);
            int step=SIZE/n;
            for(int y=0;y<SIZE;y++){
                int a=y/step*n,b=(a+n)%(n*n);
                float fy=smooth((y%step)/(float)step);
                for(int x=0;x<SIZE;x++){
                    int l=x/step,r=(l+1)%n;
                    float fx=smooth((x%step)/(float)step);
                    out[x+y*SIZE]+=weight*Mathf.lerp(Mathf.lerp(grid[a+l],grid[a+r],fx),
                        Mathf.lerp(grid[b+l],grid[b+r],fx),fy);
                }
            }
            weight*=.53f;
        }
        return out;
    }
    private static int channel(float n){return Mathf.clamp((int)(127.5f+n*150),0,255);}
    private static Texture texture(){
        Rand random=new Rand(98374);
        float[] a=noise(random),b=noise(random);
        Pixmap data=new Pixmap(SIZE,SIZE);
        try{
            for(int i=0;i<a.length;i++){
                int bright=random.chance(.003)?random.random(130,255):0;
                int dust=random.chance(.014)?random.random(64,211):0;
                data.set(i%SIZE,i/SIZE,channel(a[i])<<24|channel(b[i])<<16|bright<<8|dust);
            }
            Texture result=new Texture(data,true);
            result.setWrap(Texture.TextureWrap.repeat);
            result.setFilter(Texture.TextureFilter.mipMapLinearLinear,Texture.TextureFilter.linear);
            return result;
        }finally{data.dispose();}
    }
    void dispose(){
        if(background!=null)background.dispose();
        if(surface!=null)surface.dispose();
        if(field!=null)field.dispose();
        if(bodies!=null)bodies.dispose();
        background=surface=null;
        field=null;
        bodies=null;
    }
}
