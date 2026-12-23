package dimension;

import arc.graphics.*;
import arc.graphics.g2d.Draw;
import arc.graphics.gl.FrameBuffer;
import arc.graphics.gl.Shader;
import arc.math.Mathf;
import mindustry.Vars;
import mindustry.gen.*;
import mindustry.world.Block;
import mindustry.world.Tile;
import mindustry.world.blocks.environment.Floor;
import mindustry.world.blocks.power.LightBlock;
import mindustry.world.blocks.storage.CoreBlock;
import static mindustry.Vars.tilesize;

/** Low-resolution world-space lightmap rendered before the main 3D framebuffer pass. */
// for the future
final class WorldLights {
    static final int SIZE=256, MAX_QUADS=2048;
    private static final int STRIDE=8;
    private static final String VERT="""
        attribute vec2 a_pos;
        attribute vec2 a_uv;
        attribute vec4 a_color;
        varying vec2 v_uv;
        varying vec4 v_color;
        void main(){
            v_uv=a_uv;
            v_color=a_color;
            gl_Position=vec4(a_pos,0.0,1.0);
        }
        """;
    private static final String FRAG="""
        uniform sampler2D u_halo;
        varying vec2 v_uv;
        varying vec4 v_color;
        void main(){
            float k=texture2D(u_halo,v_uv).a;
            gl_FragColor=vec4(v_color.rgb,v_color.a*k);
        }
        """;
    private FrameBuffer buffer;
    private Texture halo;
    private Shader shader;
    private Mesh mesh;
    private final float[] data=new float[MAX_QUADS*4*STRIDE];
    private int quads;
    private float centerX,centerZ,invRadius;
    int lastSources;

    Texture texture(){
        return buffer==null?null:buffer.getTexture();
    }
    private void init(){
        if(buffer!=null)return;
        buffer=new FrameBuffer(Pixmap.Format.rgba8888,SIZE,SIZE,false);
        buffer.getTexture().setFilter(Texture.TextureFilter.linear);
        buffer.getTexture().setWrap(Texture.TextureWrap.clampToEdge);
        Pixmap pm=new Pixmap(64,64);
        try{
            for(int y=0;y<64;y++)for(int x=0;x<64;x++){
                float r=Mathf.clamp(1f-Mathf.dst(31.5f,31.5f,x,y)/31f);
                int a=(int)(Math.pow(r,1.8)*255f);
                pm.set(x,y,0xffffff00|Mathf.clamp(a,0,255));
            }
            halo=new Texture(pm);
            halo.setFilter(Texture.TextureFilter.linear);
            halo.setWrap(Texture.TextureWrap.clampToEdge);
        }finally{pm.dispose();}
        shader=new Shader(VERT,FRAG);
        mesh=new Mesh(false,MAX_QUADS*4,MAX_QUADS*6,
            new VertexAttribute(2,"a_pos"),
            new VertexAttribute(2,"a_uv"),
            new VertexAttribute(4,"a_color"));
        short[] indices=new short[MAX_QUADS*6];
        for(int q=0,i=0;q<MAX_QUADS;q++){
            short v=(short)(q*4);
            indices[i++]=v;indices[i++]=(short)(v+1);indices[i++]=(short)(v+2);
            indices[i++]=v;indices[i++]=(short)(v+2);indices[i++]=(short)(v+3);
        }
        mesh.setIndices(indices);
    }
    private void vertex(int at,float x,float y,float u,float v,float r,float g,float b,float a){
        data[at]=x;data[at+1]=y;data[at+2]=u;data[at+3]=v;
        data[at+4]=r;data[at+5]=g;data[at+6]=b;data[at+7]=a;
    }
    private void add(float wx,float wz,float lightRadiusTiles,float r,float g,float b,float strength){
        if(strength<=.005f || lightRadiusTiles<=.05f || !Float.isFinite(lightRadiusTiles))return;
        float nx=(wx-centerX)*invRadius;
        float ny=(wz-centerZ)*invRadius;
        float dr=lightRadiusTiles*invRadius;
        if(nx+dr<-1f || nx-dr>1f || ny+dr<-1f || ny-dr>1f)return;
        if(quads==MAX_QUADS)flush();
        float a=Mathf.clamp(strength);
        int base=quads*4*STRIDE;
        vertex(base,nx-dr,ny-dr,0f,0f,r,g,b,a);
        vertex(base+STRIDE,nx+dr,ny-dr,1f,0f,r,g,b,a);
        vertex(base+STRIDE*2,nx+dr,ny+dr,1f,1f,r,g,b,a);
        vertex(base+STRIDE*3,nx-dr,ny+dr,0f,1f,r,g,b,a);
        quads++;
        lastSources++;
    }
    private void add(float wx,float wz,float lightRadiusTiles,Color c,float strength){
        if(c!=null)add(wx,wz,lightRadiusTiles,c.r,c.g,c.b,strength);
    }
    private void flush(){
        if(quads==0)return;
        mesh.setVertices(data,0,quads*4*STRIDE);
        mesh.render(shader,Gl.triangles,0,quads*6);
        quads=0;
    }
    void build(float cx,float cz,float radius,int x0,int y0,int x1,int y1,Color ambient){
        init();
        centerX=cx;centerZ=cz;
        invRadius=1f/Math.max(1f,radius);
        quads=lastSources=0;
        boolean clipped=Gl.isEnabled(Gl.scissorTest);
        boolean blending=Gl.isEnabled(Gl.blend);
        boolean depth=Gl.isEnabled(Gl.depthTest);
        boolean cull=Gl.isEnabled(Gl.cullFace);
        buffer.begin();
        try{
            if(clipped)Gl.disable(Gl.scissorTest);
            if(depth)Gl.disable(Gl.depthTest);
            if(cull)Gl.disable(Gl.cullFace);
            Gl.clearColor(Math.max(ambient.r,.035f),Math.max(ambient.g,.04f),Math.max(ambient.b,.065f),1f);
            Gl.clear(Gl.colorBufferBit);
            Gl.enable(Gl.blend);
            Gl.blendFunc(Gl.srcAlpha,Gl.one);
            shader.bind();
            halo.bind(0);
            shader.setUniformi("u_halo",0);
            if(Vars.world!=null && Vars.world.tiles!=null){
                for(int j=y0;j<=y1;j++)for(int i=x0;i<=x1;i++){
                    Tile t=Vars.world.tile(i,j);
                    if(t==null)continue;
                    Floor f=t.floor();
                    if(f!=null && f.emitLight && f.lightRadius>0 && t.build==null && f.lightColor!=null)
                        add(t.x,-t.y,f.lightRadius/tilesize,f.lightColor,f.lightColor.a*.65f);
                    Building build=t.build;
                    if(build==null || !t.isCenter())continue;
                    Block b=t.block();
                    float bx=build.x/tilesize,bz=-build.y/tilesize;
                    if(build instanceof LightBlock.LightBuild lamp && b instanceof LightBlock type){
                        int c=lamp.color;
                        float s=type.brightness*Mathf.clamp(Math.max(lamp.smoothTime,lamp.efficiency));
                        add(bx,bz,type.radius/tilesize,((c>>>24)&255)/255f,((c>>>16)&255)/255f,((c>>>8)&255)/255f,s);
                    }else if(b.emitLight && b.lightRadius>0 && b.lightColor!=null){
                        float activity=Math.max(build.warmup(),build.efficiency);
                        float gain=b instanceof CoreBlock?Math.max(.85f,activity):(.28f+.72f*activity);
                        add(bx,bz,b.lightRadius/tilesize,b.lightColor,b.lightColor.a*gain);
                    }
                    if(b.drawLiquidLight && build.liquids!=null && build.liquids.current()!=null && build.liquids.currentAmount()>.01f){
                        var liq=build.liquids.current();
                        if(liq.lightColor!=null && liq.lightColor.a>.01f)
                            add(bx,bz,b.size*2.2f+1.5f,liq.lightColor,liq.lightColor.a*.75f);
                    }
                }
            }
            boolean unitLight=Vars.state==null || Vars.state.rules==null || Vars.state.rules.unitLight;
            float maxWorld=radius*tilesize;
            if(unitLight && Groups.unit!=null)for(Unit u:Groups.unit){
                if(u.dead || u instanceof BlockUnitc || u.type==null || u.type.lightRadius<=0)continue;
                if(u.within(cx*tilesize,-cz*tilesize,maxWorld+u.type.lightRadius))
                    add(u.x/tilesize,-u.y/tilesize,u.type.lightRadius/tilesize,u.type.lightColor,u.type.lightOpacity);
            }
            if(Groups.bullet!=null)for(Bullet b:Groups.bullet){
                if(b.type==null || b.type.lightRadius<=0 || b.type.lightOpacity<=0)continue;
                if(b.within(cx*tilesize,-cz*tilesize,maxWorld+b.type.lightRadius))
                    add(b.x/tilesize,-b.y/tilesize,b.type.lightRadius/tilesize,b.type.lightColor,b.type.lightOpacity);
            }
            if(Groups.draw!=null)for(Drawc d:Groups.draw){
                if(d instanceof Fire f && f.within(cx*tilesize,-cz*tilesize,maxWorld+5f*tilesize))
                    add(f.x/tilesize,-f.y/tilesize,4.5f,1f,.58f,.22f,.55f);
            }
            flush();
        }finally{
            buffer.end();
            Gl.activeTexture(Gl.texture0);
            if(cull)Gl.enable(Gl.cullFace);
            if(depth)Gl.enable(Gl.depthTest);
            if(clipped)Gl.enable(Gl.scissorTest);
            if(blending)Draw.getBlend().apply();
            else Gl.disable(Gl.blend);
        }
    }
    void dispose(){
        if(buffer!=null)buffer.dispose();
        if(halo!=null)halo.dispose();
        if(shader!=null)shader.dispose();
        if(mesh!=null)mesh.dispose();
        buffer=null;halo=null;shader=null;mesh=null;
    }
}
