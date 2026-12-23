package dimension;

import arc.graphics.*;
import arc.graphics.g2d.Draw;
import arc.graphics.g2d.TextureRegion;
import arc.graphics.gl.FrameBuffer;
import arc.graphics.gl.Shader;
import arc.math.geom.Mat3D;
import arc.math.geom.Point2;
import arc.struct.IntMap;
import arc.util.Log;
import mindustry.Vars;
import mindustry.entities.units.BuildPlan;
import mindustry.world.blocks.Autotiler;
import java.util.ArrayList;
import java.util.Arrays;
import static arc.math.geom.Geometry.d4x;
import static arc.math.geom.Geometry.d4y;

//  Render solid faces into a transparent layer first, so opacity applies once per pixel
// This layer follows the cursor even while the world framebuffer is cached on pause
final class Holograms {
    static final int PLACING=0,QUEUED=1,INVALID=2;
    static final Color[] colors={Color.valueOf("6fffd1"),Color.valueOf("ffcf76"),Color.valueOf("ff5962")};
    private static final String SHADING="""
        uniform vec3 u_tint;
        uniform float u_scale;
        varying vec3 v_light;
        vec4 hologram(vec3 material){
            vec3 lit=material*v_light;
            float intensity=dot(lit,vec3(0.27,0.61,0.12));
            float stripe=step(0.73,fract(gl_FragCoord.y/u_scale*0.2));
            vec3 paint=0.56*lit+u_tint*(0.23+0.57*intensity+0.068*stripe);
            return vec4(paint,1.0);
        }
        """;
    private static final String SINGLE=SHADING+"""
        varying vec3 v_rgb;
        uniform sampler2D u_base;
        varying vec2 v_uv;
        void main(){gl_FragColor=hologram(texture2D(u_base,v_uv).rgb*v_rgb);}
        """;
    private static final String BATCH=SHADING+"""
        varying vec3 v_rgb;
        void main(){gl_FragColor=hologram(v_rgb);}
        """;
    private static final String SPAN_VERT="""
        attribute vec3 a_pos;
        attribute vec3 a_rgb;
        uniform mat4 u_camera;
        varying vec3 v_rgb;
        varying vec3 v_light;
        void main(){
            v_rgb=a_rgb;
            v_light=vec3(1.0);
            gl_Position=u_camera*vec4(a_pos,1.0);
        }
        """;
    static final class Item {
        final BuildPlan plan=new BuildPlan();
        Models.Binding model;
        float x,y;
        int state,ports,mask;
        boolean arrow;
    }
    private final Mat3D base=new Mat3D();
    final BridgePreview bridges=new BridgePreview();
    private Actors spans;
    private final ArrayList<Item> cache=new ArrayList<>();
    private final IntMap<BuildPlan> cells=new IntMap<>();
    private final BuildPlan[] adjacent=new BuildPlan[4],existing=new BuildPlan[4];
    private FrameBuffer buffer;
    private TextureRegion screen;
    private Shader single,batch;
    private final float[] camera=new float[16];
    private boolean disabled,hasModels,hasBelts,dirty=true,lastBatch;
    private int lastCount,lastDrawn;
    private float lastHeight;
    int count,drawn,passes;
    Item get(int index){return cache.get(index);}
    void clear(){
        count=drawn=0;
        hasModels=hasBelts=false;
        cells.clear();
        bridges.clear();
    }
    void add(Models.Binding model,BuildPlan source,int state,boolean arrow){
        if(cache.size()==count)cache.add(new Item());
        Item item=cache.get(count++);
        var block=source.block;
        BuildPlan p=item.plan;
        if(item.model!=model || item.state!=state || p.block!=block || p.x!=source.x ||
            p.y!=source.y || p.rotation!=source.rotation)dirty=true;
        // The input has already applied Block.planRotation. Keep a visual copy
        // since DesktopInput reuses and moves the original plans in place.
        p.x=source.x;p.y=source.y;p.rotation=source.rotation;p.block=block;p.config=null;
        item.model=model;
        item.x=p.x+block.offset/Vars.tilesize;
        item.y=p.y+block.offset/Vars.tilesize;
        item.state=state;
        item.arrow=arrow && block.rotate && block.drawArrow;
        bridges.add(item,source,arrow);
        if(model!=null){
            hasModels=true;
            if(model.belts!=null)hasBelts=true;
        }
    }
    private void connect(){
        if(!hasBelts)return;
        for(int k=0;k<count;k++){
            BuildPlan p=cache.get(k).plan;
            int size=p.block.size,x0=p.x-(size-1)/2,y0=p.y-(size-1)/2;
            for(int j=y0;j<y0+size;j++)for(int i=x0;i<x0+size;i++)cells.put(Point2.pack(i,j),p);
        }
        for(int k=0;k<count;k++){
            Item item=cache.get(k);
            if(item.model==null || item.model.belts==null)continue;
            int ports=item.ports,mask=connections(item,item.model.belts);
            if(ports!=item.ports || mask!=item.mask)dirty=true;
            item.mask=mask;
        }
    }
    // Autotiler reads planned neighbours in absolute directions. For an empty
    // target tile its own team may be neutral, so supply friendly live ports too.
    private int connections(Item item,Belts belts){
        BuildPlan p=item.plan;
        var tile=p.tile();
        item.ports=5;
        if(tile==null || !(p.block instanceof Autotiler tiler))return 0;
        for(int i=0;i<4;i++){
            int x=p.x+d4x[i],y=p.y+d4y[i];
            adjacent[i]=cells.get(Point2.pack(x,y));
            if(adjacent[i]!=null)continue;
            var b=Vars.world.build(x,y);
            if(b!=null && b.tile!=null && b.team==Vars.player.team()){
                if(existing[i]==null)existing[i]=new BuildPlan();
                adjacent[i]=existing[i].set(b.tile.x,b.tile.y,b.rotation,b.block);
            }
        }
        int[] blend=tiler.buildBlending(tile,p.rotation,adjacent,false);
        item.ports=belts.stack?blend[3]&15:Belts.ports(blend[0],blend[2]);
        return blend[3];
    }
    private void section(Models models,Models.Binding model,Glb.Node node){
        node.world.set(base).mul(node.local);
        models.previewNode(model,node,single);
    }
    private void model(Models models,Item item){
        Models.Binding b=item.model;
        BuildPlan p=item.plan;
        if(b.belts!=null){
            b.placement(base,item.x,-item.y,p.block.size,p.rotation);
            section(models,b,b.belts.section(item.ports));
            if(b.belts.stack)section(models,b,b.belts.marker(null));
            if(b.belts.pipe || b.belts.duct){
                if((item.mask&1)==0)section(models,b,b.belts.cap(true));
                if((item.mask&4)==0 && (item.ports&4)!=0)section(models,b,b.belts.cap(false));
            }
        }else{
            // Turrets can aim during placement while their GLB base stays fixed.
            // A queued plan may also carry a rotation for a non-directional block.
            int rotation=(b.rotate || p.block.rotate)?p.rotation:0;
            b.pose(base,item.x,-item.y,p.block.size,rotation,0,0);
            for(Glb.Node node:b.glb.nodes)if(node.parts!=null)models.previewNode(b,node,single);
        }
        drawn++;
    }
    private void bind(Shader shader,Dimension.View view,int state){
        shader.bind();
        Atmosphere.bind(view.cam,shader);
        shader.setUniformMatrix4("u_camera",view.cam.combined.val);
        Color tint=colors[state];
        shader.setUniformf("u_tint",tint.r,tint.g,tint.b);
        shader.setUniformf("u_scale",buffer.getHeight()/view.getHeight());
    }
    private void paint(Dimension.View view){
        Models models=view.models;
        var groups=models.batch;
        groups.begin(view.cam);
        for(int state=0;state<colors.length;state++){
            boolean started=false;
            for(int i=0;i<count;i++){
                Item item=cache.get(i);
                if(item.state!=state || item.model==null)continue;
                if(!started){
                    bind(single,view,state);
                    single.setUniformf("u_region",0f,0f,0f,0f);
                    single.setUniformi("u_base",0);
                    started=true;
                }
                model(models,item);
            }
            if(groups.pending()){
                if(batch==null)batch=new Shader(BuildingBatch.vertexShader(groups.nativeInstances),BATCH);
                bind(batch,view,state);
                groups.drawGroups(batch);
                groups.clear();
            }
            boolean drawing=false;
            for(int i=0;i<bridges.count;i++){
                var link=bridges.get(i);
                if(link.state!=state)continue;
                if(!drawing){
                    if(spans==null){
                        spans=new Actors();
                        spans.initMesh(new Shader(SPAN_VERT,BATCH));
                    }
                    bind(spans.shader,view,state);
                    drawing=true;
                }
                BeltMotion.span(spans,link.x,-link.y,link.tx,-link.ty,link.type,null);
            }
            if(drawing)spans.flush();
        }
    }
    private void render(Dimension.View view,int w,int h){
        Draw.flush();
        if(single==null)single=new Shader(Models.VERT,SINGLE);
        if(buffer==null || buffer.getWidth()!=w || buffer.getHeight()!=h){
            if(buffer!=null)buffer.dispose();
            buffer=Dimension.View.sceneBuffer(w,h);
            buffer.getTexture().setFilter(Texture.TextureFilter.linear);
            screen=new TextureRegion(buffer.getTexture());
            screen.flip(false,true);
        }
        boolean clip=Gl.isEnabled(Gl.scissorTest),blending=Gl.isEnabled(Gl.blend),cull=Gl.isEnabled(Gl.cullFace);
        buffer.begin();
        try{
            if(clip)Gl.disable(Gl.scissorTest);
            Gl.disable(Gl.blend);
            Gl.disable(Gl.cullFace);
            Gl.enable(Gl.depthTest);
            Gl.depthFunc(Gl.less);
            Gl.depthMask(true);
            Gl.clearColor(0,0,0,0);
            Gl.clear(Gl.colorBufferBit|Gl.depthBufferBit);
            paint(view);
        }finally{
            view.models.batch.clear();
            Gl.depthMask(false);
            Gl.disable(Gl.depthTest);
            if(cull)Gl.enable(Gl.cullFace);
            if(clip)Gl.enable(Gl.scissorTest);
            if(blending)Draw.getBlend().apply();
            buffer.end();
        }
    }
    void draw(Dimension.View view,float opacity){
        dirty|=bridges.resolve(this);
        if(!hasModels || opacity<=0 || disabled)return;
        int w=view.buffer.getWidth(),h=view.buffer.getHeight();
        try{
            connect();
            // Only the static GLB layer is cached. Input, validity, adjacent
            // buildings, footprint guides and opacity remain live every frame.
            if(dirty || count!=lastCount || lastBatch!=view.cam.batch || !Arrays.equals(camera,view.cam.combined.val) ||
                buffer==null || buffer.getWidth()!=w || buffer.getHeight()!=h || lastHeight!=view.getHeight()){
                render(view,w,h);
                System.arraycopy(view.cam.combined.val,0,camera,0,camera.length);
                lastCount=count;lastDrawn=drawn;lastHeight=view.getHeight();lastBatch=view.cam.batch;
                dirty=false;
                passes++;
            }else{
                drawn=lastDrawn;
            }
            Draw.color(Color.white,opacity);
            Draw.rect(screen,view.x+view.getWidth()/2,view.y+view.getHeight()/2,view.getWidth(),view.getHeight());
            Draw.color();
        }catch(RuntimeException error){
            Log.err("Dimension: using placement footprints for this view.",error);
            disabled=true;
            drawn=0;
            dispose();
        }
    }
    void dispose(){
        if(buffer!=null)buffer.dispose();
        if(single!=null)single.dispose();
        if(batch!=null)batch.dispose();
        if(spans!=null)spans.dispose();
        spans=null;
        buffer=null;screen=null;single=batch=null;
    }
}
