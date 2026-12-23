package dimension;

import arc.*;
import arc.math.geom.*;
import mindustry.gen.*;
import arc.graphics.*;
import arc.graphics.g2d.*;
import arc.graphics.g3d.Camera3D;
import arc.graphics.gl.*;
import arc.input.KeyCode;
import arc.math.Mathf;
import arc.scene.Element;
import mindustry.input.DesktopInput;
import mindustry.input.PlaceMode;
import arc.util.*;
import mindustry.Vars;
import mindustry.game.EventType.*;
import mindustry.mod.Mod;
import mindustry.world.*;
import mindustry.world.blocks.environment.*;

//its most great render frame pipeline i think
public class Dimension extends Mod {
    private View view;
    private DesktopInput previous;
    private PilotInput pilot;
    private Camera original;
    private WorldCamera projected;

    public Dimension(){
        if(Vars.headless)return;
        Events.on(ClientLoadEvent.class,e->GraphicsOptions.register());
        Events.run(Trigger.drawOver,()->{
            if(view!=null && !view.closed && !Vars.state.isMenu() && !Vars.state.rules.fog)
                view.effects.install(view.cam);
        });
        Events.run(Trigger.postDraw,()->{if(view!=null)view.effects.capture.restore();});
        Events.run(Trigger.update,()->{
            if(view==null && (Vars.state.isMenu() || !Core.input.keyTap(KeyCode.f7)))return;
            if(view!=null && (view.closed || Vars.state.isMenu() || Vars.state.rules.fog ||
                Vars.state.isEditor() || Vars.control.input!=pilot || pilot.locked() ||
                Core.camera!=projected)){
                close();
                return;
            }
            if(view!=null && view.controls.toggleSettings())return;
            if(Core.scene.hasDialog() || Core.scene.hasKeyboard() || Vars.ui.chatfrag.shown() ||
                Vars.ui.consolefrag.shown() || Vars.ui.minimapfrag.shown()){
                if(view!=null)view.stop();
                return;
            }
            if(Vars.state.isMenu())return;
            if(Core.input.keyTap(KeyCode.f7)){
                if(view!=null){close();return;}
                if(Vars.state.rules.fog || Vars.state.isEditor() || Vars.control.input.locked() ||
                   Vars.control.input.getClass()!=DesktopInput.class){
                    Vars.ui.showInfoToast(desktopOnlyToast(),3f);
                    return;
                }
                open();
            }
            if(view!=null){
                view.controls.switchTo(GraphicsOptions.mode());
                if(view.controls.cycleTapped())view.controls.cycle();
                if(Core.input.keyTap(KeyCode.f9)){
                    view.stop();
                    view.free=!view.free;
                    view.center();
                }
                if(Vars.state.isPaused() || Vars.player.dead())view.stop();
            }
        });
        Events.on(WorldLoadEvent.class,e->{if(view!=null)close();});
    }
    private void open(){
        previous=(DesktopInput)Vars.control.input;
        if(pilot==null)pilot=new PilotInput();
        pilot.previous=previous;
        pilot.splan=null;
        pilot.shouldShoot=pilot.deleting=pilot.movedPlan=pilot.panning=false;
        pilot.controlledType=previous.controlledType;
        pilot.mode=PlaceMode.none;
        pilot.linePlans.clear();
        pilot.selectPlans.clear();
        pilot.commandMode=false;
        pilot.lastPlans.clear();
        pilot.lastUnit=Vars.player.unit();
        pilot.rotation=previous.rotation;
        pilot.isBuilding=previous.isBuilding;
        pilot.buildWasAutoPaused=previous.buildWasAutoPaused;
        view=new View();
        view.models.load();
        view.input=pilot;
        view.controls.switchTo(GraphicsOptions.mode());
        pilot.view=view;
        view.touchable=arc.scene.event.Touchable.disabled;
        view.setFillParent(true);
        view.setSize(Core.scene.getWidth(),Core.scene.getHeight());
        if(!Vars.player.dead())view.follow(Vars.player.unit());
        view.controls.snap();
        view.camera((int)view.getWidth(),(int)view.getHeight());
        original=Core.camera;
        projected=new WorldCamera(view);
        copyCamera(original,projected);
        Core.camera=projected;
        Vars.control.setInput(pilot);
        Core.scene.root.addChildBefore(Vars.ui.hudGroup,view);
        view.controls.attach();
        Vars.ui.showInfoToast(controlsToast(),4f);
    }
    static String desktopOnlyToast(){
        return GraphicsOptions.tr(
            "3D требует обычного управления ПК и карты без тумана войны",
            "3D requires standard desktop controls and a map without fog of war");
    }
    static String controlsToast(){
        return GraphicsOptions.tr(
            "F7   2D     F9   Обзор     F10   Камера     F6   Настройки 3D",
            "F7   2D     F9   Pilot / Free     F10   Camera     F6   3D settings");
    }
    private static void copyCamera(Camera from,Camera to){
        to.position.set(from.position);
        to.resize(from.width,from.height);
        to.update();
    }
    private void close(){
        view.stop();
        view.closed=true;
        view.remove();
        view.dispose();
        if(Core.camera==projected){
            copyCamera(projected,original);
            Core.camera=original;
        }
        if(Vars.control.input==pilot){
            previous.controlledType=pilot.controlledType;
            previous.rotation=pilot.rotation;
            previous.isBuilding=pilot.isBuilding;
            previous.buildWasAutoPaused=pilot.buildWasAutoPaused;
            previous.lastPlans.clear();
            previous.lastUnit=Vars.player.unit();
            previous.mode=PlaceMode.none;
            previous.splan=null;
            previous.shouldShoot=previous.deleting=previous.movedPlan=false;
            previous.linePlans.clear();
            Vars.control.setInput(previous);
        }
        pilot.view=null;
        view=null;
        projected=null;
    }
    static class PilotInput extends DesktopInput{
        View view;
        @Override public boolean locked(){
            return super.locked() || (previous!=null && previous.locked());
        }
        DesktopInput previous;
        @Override protected void updateMovement(Unit u){
            if(view==null || view.closed)return;
            if(view.free || Core.scene.hasDialog() || Core.scene.hasKeyboard() ||
                Vars.ui.chatfrag.shown() || Vars.ui.minimapfrag.shown() || Vars.ui.consolefrag.shown()){
                view.stop();
                return;
            }
            view.drive();
        }
        @Override public void panCamera(Vec2 pos){
            super.panCamera(pos);
            if(view!=null && !locked()){
                view.free=true;
                view.cx=pos.x/Vars.tilesize;
                view.cz=-pos.y/Vars.tilesize;
            }
        }
    }
    // Arc calls unproject(x,0) and unproject(0,y) for separate tile axes.
    // Perspective requires both coordinates even in those two calls.
    static class WorldCamera extends Camera{
        final View view;
        WorldCamera(View v){view=v;}
        private final Vec3 screen=new Vec3();
        @Override public Vec2 project(Vec2 point){
            screen.set(point.x/Vars.tilesize,0,-point.y/Vars.tilesize);
            view.cam.project(screen,0,0,Core.graphics.getWidth(),Core.graphics.getHeight());
            return point.set(screen.x,screen.y);
        }
        @Override public Vec2 unproject(Vec2 point){
            float mx=Core.input.mouseX(),my=Core.input.mouseY();
            if((point.x==mx && (point.y==my || point.y==0)) || (point.x==0 && point.y==my)){
                // Delay the stock pick-on-press until drag vs click is known.
                if(Core.input.keyTap(KeyCode.mouseMiddle) && Core.input.keyDown(KeyCode.mouseMiddle)
                    && mindustry.input.Binding.pick.value.key==KeyCode.mouseMiddle)return point.set(-1000,-1000);
                if(view.ground(mx,my,Core.graphics.getWidth(),Core.graphics.getHeight(),point))return point;
                return point.set(-1000,-1000);
            }
            return super.unproject(point);
        }
    }
    static class View extends Element {
        final SceneCamera cam = new SceneCamera();
        final CameraControls controls=new CameraControls(this);
        final Geometry geo = new Geometry();
        final GroundEdges groundEdges = new GroundEdges();
        final Terrain terrain=new Terrain();
        final Models models=new Models();
        final WorldEffects effects=new WorldEffects(models);
        final DropZones dropZones=new DropZones();
        final PlanPreview previews=new PlanPreview(this);
        final ShieldFields shields=new ShieldFields();
        FrameBuffer buffer;
        TextureRegion screen;
        float cx, cz, yaw = 32, tilt = 49, distance = 23;
        boolean closed;
        final Actors actors=new Actors();
        final Vec2 movement=new Vec2(),mouse=new Vec2(),aim=new Vec2();
        boolean free,over;
        float cy;
        private String statistics="";
        private long lastStats;
        private record Snapshot(double tick,float w,float h,float x,float y,float z,float yaw,float tilt,
            float distance,boolean free,int mode,int fov,int resolution,int range,int fog,int ground,int detail,int fx,int water,int sky,
            boolean lighting,float ambientA,float solar){}
        private Snapshot pausedFrame;
        private long lastRefresh;
        PilotInput input;
        void stop(){
            if(Vars.player==null)return;
            Vars.player.shooting=Vars.player.boosting=false;
            if(!Vars.player.dead())Vars.player.unit().controlWeapons(false,false);
        }
        void follow(Unit u){
            cx=u.x/Vars.tilesize;cz=-u.y/Vars.tilesize;cy=Actors.altitude(u);
        }
        void direction(float side,float front){
            if(controls.mode==GraphicsOptions.ALL && Mathf.cosDeg(tilt)<0)front=-front;
            movement.set(side,front).nor().rotate(yaw);
        }
        boolean plane(Ray ray,float h,Vec2 result){
            if(ray.direction.y>=-.001f)return false;
            float t=(h-ray.origin.y)/ray.direction.y;
            if(t<0 || t>cam.far)return false;
            result.set(ray.origin.x+t*ray.direction.x,-ray.origin.z-t*ray.direction.z).scl(Vars.tilesize);
            return true;
        }
        void drive(){
            if(width<2 || height<2 || Core.scene.hasField()){stop();return;}
            Unit u=Vars.player.unit();
            follow(u);
            Core.camera.position.set(u.x,u.y);
            camera((int)width,(int)height);
            stageToLocalCoordinates(Core.scene.screenToStageCoordinates(mouse.set(Core.input.mouseX(),Core.input.mouseY())));
            over=mouse.x>=0 && mouse.x<width && mouse.y>=0 && mouse.y<height;
            Ray ray=cam.getPickRay(mouse.x,mouse.y,0,0,(int)width,(int)height);
            boolean valid=over && (controls.eyeView()?eyeAim(ray,u):plane(ray,cy,aim));
            if(valid && !controls.eyeView()){
                // Pick a visible opponent under the pointer at its actual display height.
                float best=Float.MAX_VALUE;
                for(Unit other:Groups.unit){
                    if(other.team==u.team || other.dead || other instanceof BlockUnitc ||
                       !other.within(u,cam.range*Vars.tilesize) || !plane(ray,Actors.altitude(other),target))continue;
                    float dist=target.dst2(other.x,other.y);
                    float reach=Math.max(3f,other.hitSize*.55f);
                    if(dist<reach*reach && dist<best){aim.set(other.x,other.y);best=dist;}
                }
                if(best==Float.MAX_VALUE)pickBuilding(ray,u);
            }
            boolean shoot=valid && !Core.scene.hasMouse() && !u.activelyBuilding() &&
                (input==null?Core.input.keyDown(KeyCode.mouseLeft):Vars.player.shooting && input.block==null && !input.commandMode);
            if(input==null)direction(axis(KeyCode.d,KeyCode.a),axis(KeyCode.w,KeyCode.s));
            else direction(Core.input.axis(mindustry.input.Binding.moveX),Core.input.axis(mindustry.input.Binding.moveY));
            pilot(u,shoot,input==null?Core.input.keyDown(KeyCode.shiftLeft):Core.input.keyDown(mindustry.input.Binding.boost),valid);
        }
        // Aim is still expressed in native world XY. A horizontal ray can hit a
        // flying target or a wall even though it never intersects the ground.
        boolean eyeAim(Ray ray,Unit pilot){
            float tile=Vars.tilesize,limit=GraphicsOptions.range();
            Vec3 o=ray.origin,d=ray.direction;
            float far=Math.min(cam.far,limit+distance);
            if(d.y<-.0001f)far=Math.min(far,-o.y/d.y);
            Unit hit=null;
            if(Groups.unit!=null)for(Unit other:Groups.unit){
                if(other.team==pilot.team || other.dead || other instanceof BlockUnitc ||
                   !other.within(pilot,limit*tile))continue;
                float dx=other.x/tile-o.x,dy=Actors.altitude(other)-o.y,dz=-other.y/tile-o.z;
                float t=dx*d.x+dy*d.y+dz*d.z;
                if(t<0)continue;
                float r=Math.max(.375f,other.hitSize*.55f/tile);
                float offset=r*r-(dx*dx+dy*dy+dz*dz-t*t);
                if(offset<0)continue;
                float near=Math.max(0,t-Mathf.sqrt(offset));
                if(near<far){hit=other;far=near;}
            }
            // Walk crossed tile boundaries exactly, including grazing rays.
            int x=Mathf.floor(o.x+.5f),y=Mathf.floor(.5f-o.z);
            int sx=d.x<0?-1:1,sy=d.z>0?-1:1;
            float stepX=1/Math.max(.000001f,Math.abs(d.x)),stepY=1/Math.max(.000001f,Math.abs(d.z));
            float tx=(.5f+sx*(x-o.x))*stepX,ty=(.5f+sy*(y+o.z))*stepY;
            for(float t=0;t<far;){
                Tile cell=Vars.world.tile(x,y);
                if(cell!=null && cell.build!=null && cell.build.team!=pilot.team &&
                    pilot.within(cell.build,limit*tile) &&
                    o.y+Math.min(t*d.y,Math.min(far,Math.min(tx,ty))*d.y)<=effects.roof(cell.build)){
                    aim.set(cell.build.x,cell.build.y);
                    return true;
                }
                if(tx<ty){t=tx;tx+=stepX;x+=sx;}
                else{t=ty;ty+=stepY;y+=sy;}
            }
            if(hit!=null){
                aim.set(hit.x,hit.y);
                return true;
            }
            if(plane(ray,0,aim) && aim.dst2(pilot.x,pilot.y)<=Mathf.sqr(limit*tile))return true;
            float flat=Mathf.len(d.x,d.z);
            if(flat<.0001f)return false;
            float range=Math.min(limit*tile,Math.max(8*tile,pilot.type.range));
            aim.set(pilot.x+range*d.x/flat,pilot.y-range*d.z/flat);
            return true;
        }
        void pickBuilding(Ray ray,Unit u){
            // Walk the short vertical span occupied by building cubes.
            for(float h=Vars.maxBlockSize;h>=0;h-=.25f){
                if(!plane(ray,h,target))continue;
                Tile t=Vars.world.tileWorld(target.x,target.y);
                if(t==null || t.block().isAir() || h>t.block().size)continue;
                if(t.build!=null && t.build.team!=u.team)aim.set(t.build.x,t.build.y);
                return;
            }
        }
        final Vec2 target=new Vec2();
        void pilot(Unit u,boolean fire,boolean boost,boolean valid){
            boolean flyingMech=u instanceof Mechc && u.isFlying();
            Vars.player.boosting=boost;
            Vars.player.shooting=fire && !flyingMech;
            if(fire)u.mineTile=null;
            if(valid && fire && u.type.omniMovement && u.type.faceTarget && !flyingMech)
                u.lookAt(u.angleTo(aim.x,aim.y));
            else u.lookAt(u.prefRotation());
            u.movePref(movement.scl(u.speed()));
            if(valid)u.aim(aim.x,aim.y,true);
            u.controlWeapons(true,Vars.player.shooting);
            Vars.player.mouseX=u.aimX();
            Vars.player.mouseY=u.aimY();
        }
        View(){center();}
        void center(){
            cx = Core.camera.position.x / Vars.tilesize;
            cz = -Core.camera.position.y / Vars.tilesize;
        }
        int axis(KeyCode a, KeyCode b){
            return (Core.input.keyDown(a)?1:0) - (Core.input.keyDown(b)?1:0);
        }
        boolean tracking,dragging;
        int lastX,lastY;
        static final float minTilt=25f,maxTilt=89f;
        void cancelOrbit(){tracking=dragging=controls.wheeled=false;}
        // Distances are screen pixels, independent of render rate. Keep sub-threshold
        // displacement until the cursor actually leaves the click radius.
        boolean orbit(boolean tap,boolean held,boolean released,boolean onHud,int mx,int my){
            if(tap){
                tracking=!onHud && held;
                dragging=false;
                lastX=mx;
                lastY=my;
            }
            if(!tracking){if(!held)controls.wheeled=false;return false;}
            int dx=mx-lastX,dy=my-lastY;
            if(held || released){
                if(!dragging && dx*dx+dy*dy>=16)dragging=true;
                if(dragging){
                    controls.rotate(dx,dy);
                    lastX=mx;
                    lastY=my;
                }
            }
            if(held)return false;
            boolean click=released && !onHud && !dragging && !controls.wheeled;
            cancelOrbit();
            return click;
        }
        void mouseOrbit(){
            KeyCode key=KeyCode.mouseMiddle;
            boolean pick=orbit(Core.input.keyTap(key),Core.input.keyDown(key),Core.input.keyRelease(key),
                Core.scene.hasMouse(),Core.input.mouseX(),Core.input.mouseY());
            // The HUD updates immediately after the world layer. Reproduce just
            // the tap for its native picker, without changing saved bindings.
            if(pick && mindustry.input.Binding.pick.value.key==key){
                Core.input.getKeyboard().keyDown(key);
                Core.input.getKeyboard().keyUp(key);
            }
        }
        @Override public void act(float delta){
            super.act(delta);
            if(closed || Core.scene.hasDialog() || Core.scene.hasKeyboard() || Vars.ui.chatfrag.shown()
                || Vars.ui.consolefrag.shown() || Vars.ui.minimapfrag.shown()){
                cancelOrbit();
                return;
            }
            mouseOrbit();
            float dt = Math.min(delta, .06f);
            controls.turn(axis(KeyCode.o,KeyCode.u)*78*dt,axis(KeyCode.i,KeyCode.k)*60*dt);
            controls.edges(dt);
            controls.zoom(axis(KeyCode.pageDown,KeyCode.pageUp)*dt);
            if(!free){if(!Vars.player.dead())follow(Vars.player.unit());controls.smooth(dt);return;}
            controls.pan(dt);
            controls.smooth(dt);
        }
        @Override public void draw(){
            if(closed || width < 2 || height < 2 || Vars.state.isMenu() || Vars.state.rules.fog) return;
            Draw.flush();
            try{
                refresh(Vars.state.isPaused(),Time.millis());
                Draw.color();
                Draw.rect(screen,x+width/2,y+height/2,width,height);
                dropZones.draw(cam,x,y,width,height);
                previews.draw();
                Draw.reset();
                Lines.stroke(1);
                if(GraphicsOptions.stats()){
                    long now=Time.millis();
                    if(now-lastStats>250 || statistics.isEmpty()){
                        lastStats=now;
                        statistics=Core.graphics.getFramesPerSecond()+" FPS   ·   "+buffer.getWidth()+" × "+buffer.getHeight();
                    }
                    mindustry.ui.Fonts.outline.draw(statistics,x+width/2,y+height-12,Align.center);
                }
                if(over && !tracking && !free && !Vars.player.dead() && !Core.scene.hasMouse() && !Core.scene.hasDialog() && input!=null && input.block==null && input.mode!=PlaceMode.breaking && !input.commandMode){
                    float mx=x+mouse.x,my=y+mouse.y;
                    for(int i=0;i<2;i++){
                        Draw.color(i==0?Color.black:Vars.player.shooting?Actors.exhaust:Actors.cyan);
                        Lines.stroke(i==0?3:1);
                        Lines.circle(mx,my,7);
                        Lines.line(mx-11,my,mx-4,my);
                        Lines.line(mx+4,my,mx+11,my);
                        Lines.line(mx,my-11,mx,my-4);
                        Lines.line(mx,my+4,mx,my+11);
                    }
                    Draw.color();
                }
                Draw.flush();
            }catch(RuntimeException err){
                Log.err(err);
                closed = true;
                Core.app.post(() -> Vars.ui.showException(err));
            }
        }
        // Only the world texture is retained. Placement plans and the native HUD
        // remain live. Refresh periodically for cosmetic changes outside the tick.
        boolean refresh(boolean paused,long now){
            var rules=Vars.state!=null?Vars.state.rules:null;
            Snapshot state=paused?new Snapshot(Vars.state.tick,width,height,controls.renderX(),controls.renderY(),controls.renderZ(),
                controls.renderYaw(),controls.renderTilt(),controls.renderDistance(),free,
                controls.mode,GraphicsOptions.fov(),GraphicsOptions.resolution(),GraphicsOptions.range(),
                GraphicsOptions.fog(),GraphicsOptions.read(Terrain.setting,Terrain.NORMAL,0,2),
                GraphicsOptions.detail(),GraphicsOptions.effects(),GraphicsOptions.water(),GraphicsOptions.sky(),
                rules!=null && rules.lighting,rules!=null && rules.ambientLight!=null?rules.ambientLight.a:0f,
                rules!=null?rules.solarMultiplier:1f):null;
            if(paused && now>=lastRefresh && now-lastRefresh<250 && state.equals(pausedFrame)){
                effects.clear();
                return false;
            }
            render();
            lastRefresh=now;
            pausedFrame=state;
            return true;
        }
        static FrameBuffer sceneBuffer(int w,int h){

            var builder=new GLFrameBuffer.FrameBufferBuilder(w,h);
            builder.addBasicColorTextureAttachment(Pixmap.Format.rgba8888);
            builder.addDepthRenderBuffer(GL30.GL_DEPTH_COMPONENT24);
            return builder.build();
        }
        void camera(int w,int h){
            controls.position(w,h);
        }
        boolean ground(float x,float y,float w,float h,Vec2 out){
            return w>0 && h>0 && plane(cam.getPickRay(x,y,0,0,w,h),0,out) &&
                (!cam.active || cam.inRange(out.x/Vars.tilesize,-out.y/Vars.tilesize,0));
        }
        void render(){
            float scale=GraphicsOptions.resolution()*.01f;
            int w=Math.max(2,Math.round(width*scale)),h=Math.max(2,Math.round(height*scale));
            if(buffer==null || buffer.getWidth()!=w || buffer.getHeight()!=h){
                if(buffer!=null) buffer.dispose();
                buffer=sceneBuffer(w,h);
                buffer.getTexture().setFilter(Texture.TextureFilter.linear);
                screen=new TextureRegion(buffer.getTexture());
                screen.flip(false,true);
            }
            camera((int)width,(int)height);
            int radius=GraphicsOptions.range();
            cam.bounds(cx,cz,radius);
            int x0=Math.max(0,(int)cx-radius),x1=Math.min(Vars.world.width()-1,(int)cx+radius);
            int y0=Math.max(0,(int)-cz-radius),y1=Math.min(Vars.world.height()-1,(int)-cz+radius);
            // Render the lightmap before entering the main scene framebuffer.
            cam.air.prepareLights(cam,x0,y0,x1,y1);
            Gl.depthMask(true);
            buffer.begin();
            boolean clipped=Gl.isEnabled(Gl.scissorTest);
            if(clipped) Gl.disable(Gl.scissorTest);
            try{
                cam.detail=GraphicsOptions.detail();
                cam.effects=GraphicsOptions.effects();
                Gl.disable(Gl.cullFace);
                cam.air.begin(cam,h,GraphicsOptions.fog(),GraphicsOptions.sky());
                Gl.enable(Gl.depthTest);
                Gl.depthFunc(Gl.less);
                // Bounds and distance haze share a centre, independent of camera pitch.
                // The base and the directional masks share identical surface vertices.
                boolean blending=Gl.isEnabled(Gl.blend);
                Gl.depthFunc(Gl.lequal);
                Blending.normal.apply();
                try{
                    int level=Core.settings==null?Terrain.NORMAL:Core.settings.getInt(Terrain.setting,Terrain.NORMAL);
                    terrain.draw(this,x0,y0,x1,y1,level);
                }finally{
                    Gl.depthFunc(Gl.less);
                    if(blending)Draw.getBlend().apply();
                    else Gl.disable(Gl.blend);
                }
                shields.begin();
                for(int j=y0;j<=y1;j++){
                    for(int i=x0;i<=x1;i++){
                        Tile t=Vars.world.tile(i,j);
                        if(t==null)continue;
                        Block b=t.block();
                        if(b.isAir() || !t.isCenter()) continue;
                        if(b instanceof mindustry.world.blocks.defense.ForceProjector ||
                           b instanceof mindustry.world.blocks.defense.BaseShield)shields.observe(cam,t.build);
                        boolean rock=b instanceof StaticWall;
                        float size=rock?1:Math.max(1,b.size);
                        float bx=t.build==null ? i : t.build.x/Vars.tilesize;
                        float bz=t.build==null ? -j : -t.build.y/Vars.tilesize;
                        if(!models.blocks.isEmpty() && models.submit(b,t.build,bx,bz,size))continue;
                        if(cam.visible(bx,size*.5f,bz,size*.5f,size*.5f))
                            geo.cube(bx,bz,size,rock ? region(b,t) : valid(b.fullIcon,b.region));
                    }
                }
                geo.flush();
                models.ores.draw(cam);
                models.flush(cam);
                if(Groups.unit!=null){
                    actors.begin(cam);
                    Unit self=Vars.player==null || Vars.player.dead()?null:Vars.player.unit();
                    cam.hiddenPilot=self!=null && !free && controls.hidePlayer(self)?self:null;
                    models.units.batch.begin(cam);
                    for(Unit u:Groups.unit){
                        if(u==self || u.dead || u instanceof BlockUnitc ||
                           !u.within(cx*Vars.tilesize,-cz*Vars.tilesize,(radius+u.hitSize/Vars.tilesize)*Vars.tilesize))continue;
                        if(!models.units.draw(cam,u) && cam.visible(u.x/Vars.tilesize,Actors.altitude(u),
                            -u.y/Vars.tilesize,4,4))actors.unit(u,false);
                    }
                    models.units.batch.flush(cam);
                    if(Groups.bullet!=null)for(Bullet b:Groups.bullet){
                        if((cam.effects==0 || !effects.bullets.contains(b.id)) &&
                            cam.visible(b.x/Vars.tilesize,2,-b.y/Vars.tilesize,.7f,3))actors.bullet(b);
                    }
                    actors.flush();
                    if(self!=null && !(self instanceof BlockUnitc)){
                        if(self.mineTile!=null)actors.mining(self);
                        if(cam.hiddenPilot==null && cam.inRange(self.x/Vars.tilesize,-self.y/Vars.tilesize,3)){
                            if(models.units.draw(cam,self))actors.reticle(self,models.units.get(self).span);
                            else actors.unit(self,true);
                        }
                        actors.flush();
                    }
                }
                effects.draw(cam,cx,cz,radius);
                shields.draw(cam,x0,y0,x1,y1);
            }finally{
                Gl.activeTexture(Gl.texture0);
                Gl.disable(Gl.depthTest);
                Gl.depthMask(false);
                buffer.end();
                if(clipped) Gl.enable(Gl.scissorTest);
            }
        }
        void floor(Tile t){
            geo.top(t.x,0,-t.y,1,region(t.floor(),t),1);
            groundEdges.draw(geo,t);
            overlay(t);
        }
        void overlay(Tile t){
            if(!t.overlay().isAir() && !models.ores.submit(t,cam))geo.top(t.x,0,-t.y,1,region(t.overlay(),t),-1);
        }
        TextureRegion valid(TextureRegion a,TextureRegion b){
            return a!=null && a.found()?a:b!=null && b.found()?b:Core.atlas.white();
        }
        TextureRegion region(Block b,Tile t){
            TextureRegion[] v=b.variantRegions;
            if(v!=null && v.length>0){
                int k=b instanceof Floor ? ((Floor)b).variant(t.x,t.y,v.length) : Mathf.randomSeed(t.pos(),0,v.length-1);
                return valid(v[k],b.fullIcon);
            }
            return valid(b.region,b.fullIcon);
        }
        void dispose(){
            controls.detach();
            cam.air.dispose();
            terrain.dispose();
            shields.dispose();
            previews.dispose();
            effects.dispose();
            actors.dispose();
            models.dispose();
            geo.dispose();
            if(buffer!=null) buffer.dispose();
        }
    }
}
