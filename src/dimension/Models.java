package dimension;

import arc.files.Fi;
import arc.graphics.*;
import arc.graphics.g3d.Camera3D;
import arc.graphics.gl.Shader;
import arc.math.geom.*;
import arc.math.Mathf;
import mindustry.world.blocks.power.PowerGenerator.GeneratorBuild;
import mindustry.world.blocks.units.RepairTurret.RepairPointBuild;
import mindustry.world.blocks.units.UnitFactory.UnitFactoryBuild;
import mindustry.world.blocks.units.UnitAssembler.UnitAssemblerBuild;
import mindustry.world.blocks.units.Reconstructor.ReconstructorBuild;
import mindustry.world.blocks.payloads.*;
import mindustry.world.blocks.payloads.BlockProducer.BlockProducerBuild;
import mindustry.world.blocks.payloads.PayloadConveyor.PayloadConveyorBuild;
import mindustry.world.blocks.payloads.PayloadRouter.PayloadRouterBuild;
import mindustry.world.blocks.payloads.PayloadMassDriver.PayloadDriverBuild;
import mindustry.world.blocks.defense.*;
import mindustry.world.blocks.power.LightBlock.LightBuild;
import mindustry.world.blocks.logic.CanvasBlock.CanvasBuild;
import mindustry.world.blocks.logic.LogicDisplay.LogicDisplayBuild;
import mindustry.world.blocks.logic.TileableLogicDisplay;
import mindustry.world.blocks.logic.TileableLogicDisplay.TileableLogicDisplayBuild;
import mindustry.world.blocks.campaign.*;
import mindustry.world.blocks.defense.AutoDoor.AutoDoorBuild;
import mindustry.world.blocks.defense.Door.DoorBuild;
import mindustry.world.blocks.defense.ShieldWall;
import mindustry.world.blocks.defense.ShieldWall.ShieldWallBuild;
import arc.util.*;
import arc.util.serialization.Jval;
import mindustry.Vars;
import mindustry.gen.Building;
import mindustry.world.Block;
import mindustry.world.blocks.defense.turrets.Turret.TurretBuild;
import mindustry.world.blocks.defense.turrets.BaseTurret.BaseTurretBuild;
import mindustry.world.blocks.distribution.*;
import mindustry.world.blocks.distribution.DirectionBridge.DirectionBridgeBuild;
import mindustry.world.blocks.distribution.ItemBridge.ItemBridgeBuild;
import java.util.*;

final class Models {
    static final String VERT=Atmosphere.VERT+Atmosphere.LIGHT+"attribute vec3 a_pos;attribute vec2 a_uv;attribute vec3 a_normal;\n"+
        "uniform mat4 u_camera,u_model,u_normal;uniform vec4 u_region;uniform vec3 u_rgb;varying vec2 v_uv;varying vec3 v_rgb;varying vec3 v_light;\n"+
        "void main(){v_uv=a_uv;v_rgb=u_rgb;vec3 n=normalize(u_normal[0].xyz*a_normal.x+u_normal[1].xyz*a_normal.y+u_normal[2].xyz*a_normal.z);"+
        "vec3 wp=u_model[0].xyz*a_pos.x+u_model[1].xyz*a_pos.y+u_model[2].xyz*a_pos.z+u_model[3].xyz;"+
        "v_light=u_region.z>0.0?vec3(1.0):sceneLight(n,wp,1.0);"+
        "if(u_region.z>0.0){v_uv=u_region.xy+a_uv*u_region.zw;}"+
        "v_site=wp.xz;gl_Position=u_camera*vec4(wp,1.0);}";
    static final String FRAG=Atmosphere.FRAG+"uniform sampler2D u_base;varying vec2 v_uv;varying vec3 v_rgb;varying vec3 v_light;\n"+
        "void main(){gl_FragColor=air(vec4(texture2D(u_base,v_uv).rgb*v_rgb*v_light,1.0));}";
    static final class Spin {
        final float speed;
        final Vec3 axis;
        final boolean constant;
        Spin(Jval a){
            Glb.require("rotation".equals(a.getString("type","rotation")),"rotation only");
            speed=a.getFloat("speed",90);
            Glb.require(Float.isFinite(speed),"speed");
            String source=a.getString("source","efficiency");
            constant=source.equals("time");
            Glb.require(constant || source.equals("efficiency"),"animation source");
            axis=switch(a.getString("axis","Y")){
                case "X"->new Vec3(1,0,0);
                case "Y"->new Vec3(0,1,0);
                case "Z"->new Vec3(0,0,1);
                default->throw new IllegalArgumentException("axis");
            };
        }
    }
    static boolean open(Building b){
        return b instanceof DoorBuild door && door.open || b instanceof AutoDoorBuild automatic && automatic.open;
    }
    enum Indicator {
        none,charge,generation,power,work,heat,door,shield,projector,lamp,launch,landing,accelerator;
        private static float projectorLevel(Building b){
            if(b instanceof MendProjector.MendBuild m)return m.heat;
            if(b instanceof OverdriveProjector.OverdriveBuild o)return o.heat;
            if(b instanceof ForceProjector.ForceBuild f)return f.broken?0:f.warmup;
            if(b instanceof BaseShield.BaseShieldBuild s)return s.broken?0:1;
            if(b instanceof RegenProjector.RegenProjectorBuild r)return r.warmup;
            return b.warmup();
        }
        float level(Building b){
            if(b==null)return 1;
            return Mathf.clamp(switch(this){
                case charge -> b.power==null?1:b.power.status;
                case generation -> b instanceof GeneratorBuild g?g.productionEfficiency:b.efficiency;
                case power -> b.power==null || b.power.graph==null?1:b.power.graph.getSatisfaction();
                case shield -> b instanceof ShieldWallBuild wall && b.block instanceof ShieldWall type
                    ?wall.shield/Math.max(1,type.shieldHealth):1;
                case projector -> projectorLevel(b);
                case launch -> b instanceof LaunchPad.LaunchPadBuild p && b.block instanceof LaunchPad pad
                    ?p.launchCounter/Math.max(1,pad.launchTime):0;
                case landing -> b instanceof LandingPad.LandingPadBuild p && p.arriving!=null?1:0;
                case accelerator -> b instanceof Accelerator.AcceleratorBuild a?Math.max(a.heat,a.launchHeat):0;
                case work -> b instanceof mindustry.world.blocks.production.Incinerator.IncineratorBuild burner
                    ?burner.heat:b instanceof mindustry.world.blocks.production.ItemIncinerator.ItemIncineratorBuild
                    ?b.efficiency:b.warmup();
                case heat -> b instanceof mindustry.world.blocks.heat.HeatBlock h?h.heatFrac():b.warmup();
                default -> 1;
            });
        }
    }
    // A linear slide follows the native production cycle, returning at the seam.
    static final class Stroke {
        final int node;
        final float[] travel;
        final int cycles;
        Stroke(Binding owner,Jval spec){
            node=owner.findNode(spec.getString("node","Slide"));
            travel=Glb.vector(spec.get("travel"),0,0,0);
            cycles=spec.getInt("cycles",1);
            Glb.require(cycles>0 && cycles<=100,"stroke cycles");
        }
        void apply(Mat3D world,Building build){
            float value=build instanceof UnitFactoryBuild f?f.fraction():
                build instanceof ReconstructorBuild r?r.fraction():
                build instanceof BlockProducerBuild p?p.fraction():
                build instanceof UnitAssemblerBuild a?a.progress:build.progress();
            float p=Float.isFinite(value)?Mathf.clamp(value):0;
            float t=.5f-.5f*Mathf.cos(2*Mathf.pi*p*cycles);
            world.translate(t*travel[0],t*travel[1],t*travel[2]);
        }
    }
    static final class Clock {float progress,last;boolean started;}
    static final class Binding {
        final Glb glb;
        final Spin[] spins;
        final Belts belts;
        final int mount,barrels;
        final float scale,angle;
        final boolean rotate;
        final String team,liquid,item,indicatorMaterial;
        final Indicator indicator;
        final float terminal,payloadDeck;
        final boolean payloadDriver;
        final int left,right;
        final int hammer;
        final Glb.Node gate,display;
        final int lever;
        final Stroke stroke;
        final WeakHashMap<Building,Clock> clocks=new WeakHashMap<>();
        boolean animated;
        final boolean dynamic;
        Binding(Glb asset,Jval spec){
            glb=asset;
            indicator=Indicator.valueOf(spec.getString("indicator","none"));
            indicatorMaterial=spec.getString("indicatorMaterial","Active");
            payloadDriver=spec.getBool("payloadDriver",false);
            payloadDeck=spec.getFloat("payloadDeck",0);
            Glb.require(Float.isFinite(payloadDeck) && payloadDeck>=0,"payload height");
            terminal=spec.getFloat("terminal",0);
            Glb.require(Float.isFinite(terminal) && terminal>=0,"power terminal");
            display=spec.getBool("display",false)?glb.nodes.get(findNode("Display")):null;
            lever=spec.getBool("toggle",false)?findNode("Lever"):-1;
            gate=spec.getBool("door",false)?glb.nodes.get(findNode("Gate")):null;
            stroke=spec.has("stroke")?new Stroke(this,spec.get("stroke")):null;
            item=spec.getString("itemMaterial","");
            left=spec.getBool("grab",false)?findNode("Left"):-1;
            right=left>=0?findNode("Right"):-1;
            liquid=spec.getString("liquidMaterial","");
            hammer=spec.getBool("hammer",false)?findNode("Hammer"):-1;
            belts=spec.getBool("conduit",false)?new Belts(asset,"pipe"):spec.has("conveyor")?new Belts(asset,spec.getString("conveyor")):null;
            scale=spec.getFloat("scale",1f);
            angle=spec.getFloat("yaw",0);
            Glb.require(scale>0 && Float.isFinite(scale) && Float.isFinite(angle),"invalid scale or yaw");
            rotate=spec.getBool("rotate",true);
            team=spec.getString("teamMaterial","TeamColor");
            boolean turret=spec.getBool("turret",false);
            mount=turret?findNode("Mount"):-1;
            barrels=turret?findNode("Barrels"):-1;
            if(turret)Glb.require((!rotate || payloadDriver) && glb.nodes.get(barrels).parent==mount,"turret hierarchy");
            spins=new Spin[glb.nodes.size()];
            if(spec.has("animations"))for(Jval a:spec.get("animations").asArray()){
                String node=a.getString("node","");
                int match=findNode(node);
                Glb.require(!node.isEmpty() && match>=0 && spins[match]==null,"unknown or duplicate node "+node);
                spins[match]=new Spin(a);
                animated=true;
            }
            dynamic=mount>=0 || animated || stroke!=null || hammer>=0 || lever>=0 || left>=0 || payloadDeck>0 || payloadDriver;
        }
        private int findNode(String name){
            int match=-1;
            for(int i=0;i<glb.nodes.size();i++)if(glb.nodes.get(i).name.equals(name)){
                Glb.require(match<0,"ambiguous node "+name);
                match=i;
            }
            Glb.require(match>=0,"unknown node "+name);
            return match;
        }
        float progress(Building b){
            if(!animated || b==null)return 0;
            Clock c=clocks.computeIfAbsent(b,k->new Clock());
            float now=Time.time;
            if(c.started && b.enabled)c.progress+=Math.max(0,Math.min(6,now-c.last))*Math.max(0,b instanceof GeneratorBuild g?g.productionEfficiency:b.efficiency)/60f;
            c.started=true;c.last=now;
            return c.progress;
        }
        void placement(Mat3D base,float x,float z,float size,int rotation){
            float k=size*scale/glb.span;
            base.idt().translate(x,0,z).rotate(0,1,0,angle+(rotate?90*rotation:0))
                .scale(k,k,k).translate(-(glb.maxX+glb.minX)*.5f,-glb.minY,-(glb.maxZ+glb.minZ)*.5f);
        }
        void pose(Mat3D base,float x,float z,float size,int rotation,float progress,float seconds){
            pose(base,x,z,size,rotation,progress,seconds,null);
        }
        void pose(Mat3D base,float x,float z,float size,int rotation,float progress,float seconds,Building build){
            placement(base,x,z,size,rotation);
            if(!dynamic){
                for(int i=0;i<spins.length;i++){
                    Glb.Node node=glb.nodes.get(i);
                    node.world.set(node.parent<0?base:glb.nodes.get(node.parent).world).mul(node.local);
                }
                return;
            }
            for(int i=0;i<spins.length;i++){
                Glb.Node node=glb.nodes.get(i);
                node.world.set(node.parent<0?base:glb.nodes.get(node.parent).world).mul(node.local);
                // Match Turret.placeEnded before a live build exists. Barrels inherit
                // Mount's heading. Rotating platforms already turned in placement().
                if(i==mount && build==null && !rotate && rotation!=0)
                    node.world.rotate(0,1,0,90f*rotation);
                if(mount>=0 && build instanceof BaseTurretBuild turret){
                    if(i==mount)node.world.rotate(0,1,0,turret.rotation);
                    // The client supplies recoil in world units. The barrels
                    // already inherit the mounting angle and block scale.
                    if(i==barrels && turret instanceof TurretBuild firing){
                        float recoil=firing.recoilOffset.len()/Vars.tilesize;
                        node.world.translate(-recoil*glb.span/(size*scale),0,0);
                    }
                }
                if(mount>=0 && build instanceof MassDriver.MassDriverBuild driver){
                    if(i==mount)node.world.rotate(0,1,0,driver.rotation);
                    if(i==barrels)node.world.translate(-.115f*arc.math.Mathf.clamp(driver.reloadCounter),0,0);
                }
                if(i==mount && build instanceof RepairPointBuild repair)
                    node.world.rotate(0,1,0,repair.rotation);
                if(payloadDriver && build instanceof PayloadDriverBuild driver){
                    if(i==mount)node.world.rotate(0,1,0,driver.turretRotation-90*rotation);
                    if(i==barrels)node.world.translate(-.062f*Mathf.clamp(driver.reloadCounter),0,0);
                }
                if(payloadDeck>0 && build instanceof PayloadConveyorBuild conveyor){
                    if(node.name.equals("Turntable") && conveyor instanceof PayloadRouterBuild router)
                        node.world.rotate(0,1,0,router.smoothRot-rotation*90);
                    if(node.name.equals("Trays"))
                        node.world.translate((Mathf.clamp(conveyor.curInterp)*10%1)*.1f,0,0);
                }
                if((i==left || i==right) && build!=null && build.items!=null && build.block.itemCapacity>0){
                    float load=arc.math.Mathf.clamp((float)build.items.total()/build.block.itemCapacity);
                    node.world.translate(0,0,(i==left?1:-1)*.123f*load);
                }
                if(i==hammer && build instanceof mindustry.world.blocks.production.BurstDrill.BurstDrillBuild drill)
                    node.world.translate(0,.136f*arc.math.Mathf.clamp(drill.smoothProgress),0);
                if(i==lever && build!=null && !build.enabled)node.world.translate(.326f,0,0);
                if(stroke!=null && stroke.node==i && build!=null)stroke.apply(node.world,build);
                Spin spin=spins[i];
                if(spin!=null)node.world.rotate(spin.axis,(spin.speed*(spin.constant?seconds:progress))%360f);
            }
        }
    }
    final UnitModels units=new UnitModels();
    final Map<String,Binding> blocks=new HashMap<>();
    final Map<String,Glb> cache=new HashMap<>();
    final Mat3D base=new Mat3D(),normal=new Mat3D();
    Shader shader;
    Texture white;
    void load(){
        try{
            var mod=Vars.mods.getMod("dimension-view");
            if(mod!=null)read(mod.root.child("models"));
            read(Vars.dataDirectory.child("dimension-models"));
        }catch(RuntimeException ex){Log.warn("Dimension models: @",ex.toString());}
    }
    void read(Fi dir){
        try{
            dir=ModelPack.open(dir);
            Fi index=dir.child("index.json");
            if(!index.exists())return;
            Jval data=Jval.read(index.readString());
            Glb.require(data.getInt("version",-1)==1,"manifest version");
            if(data.has("units")){
                try{units.read(dir,data.getString("units"));}
                catch(RuntimeException ex){Log.warn("Dimension unit library: @",ex.toString());}
            }
            if(data.has("ores")){
                try{
                    String file=data.getString("ores");
                    Glb.require(file.matches("[A-Za-z0-9_-]+[.]glb"),"ore filename");
                    ores.read(dir.child(file));
                }catch(RuntimeException ex){Log.warn("Dimension ores: @",ex.toString());}
            }
            if(data.has("resources")){
                try{
                    String file=data.getString("resources");
                    Glb.require(file.matches("[A-Za-z0-9_-]+[.]glb"),"resource filename");
                    motion.readResources(dir.child(file));
                }catch(RuntimeException ex){Log.warn("Dimension resources: @",ex.toString());}
            }
            if(!data.has("blocks"))return;
            for(Jval spec:data.get("blocks").asArray()){
                try{
                    String name=spec.getString("block",""),file=spec.getString("model","");
                    Glb.require(!name.isBlank() && file.matches("[A-Za-z0-9_-]+[.]glb"),"block or GLB filename");
                    Fi src=dir.child(file);
                    String key=src.path();
                    Glb asset=cache.get(key);
                    if(asset==null){
                        Glb.require(src.exists() && src.length()<=33554432,"missing or oversized "+file);
                        asset=new Glb(src.readBytes());
                        cache.put(key,asset);
                    }
                    Binding binding=new Binding(asset,spec);
                    if(white==null){
                        Pixmap pm=new Pixmap(1,1);
                        try{pm.fill(0xffffffff);white=new Texture(pm);}finally{pm.dispose();}
                    }
                    if(shader==null){
                        shader=new Shader(VERT,FRAG);
                    }
                    blocks.put(name,binding);
                }catch(RuntimeException ex){Log.warn("Dimension entry @: @",spec.toString(),ex.toString());}
            }
        }catch(RuntimeException ex){Log.warn("Dimension models @: @",dir,ex.toString());}
    }
    // Keep the terrain batch intact. Reuse submission records between frames.
    static final class Instance {Binding binding; Building build; float x,z,size; boolean visible;}
    final BuildingBatch batch=new BuildingBatch();
    int lastVisible,lastSkipped;
    final Color accent=new Color();
    final ArrayList<Instance> queue=new ArrayList<>();
    int count;
    final OreDeposits ores=new OreDeposits();
    final GridLinks grid=new GridLinks();
    final BeltMotion motion=new BeltMotion();
    private final Map<Building,Instance> bridges=new IdentityHashMap<>();
    Instance link(Building b){
        if(b instanceof DirectionBridgeBuild d)return bridges.get(d.findLink());
        if(b instanceof ItemBridgeBuild i && i.link!=-1 && b.block instanceof ItemBridge bridge){
            var end=Vars.world.tile(i.link);
            if(end!=null && bridge.linkValid(b.tile,end))return bridges.get(end.build);
        }
        return null;
    }
    boolean submit(Block block,Building build,float x,float z,float size){
        if(count==0)grid.segments=0;
        Binding b=blocks.get(block.name);
        if(b==null)return false;
        if(queue.size()==count)queue.add(new Instance());
        Instance i=queue.get(count++);
        i.binding=b;i.build=build;i.x=x;i.z=z;i.size=size;
        grid.submit(i);
        if(build!=null && (block instanceof ItemBridge || block instanceof DirectionBridge))
            bridges.put(build,i);
        return true;
    }
    private static final Color empty=Color.valueOf("38495b");
    static Color itemColor(Building build){
        return build.config() instanceof mindustry.type.Item selected?selected.color:empty;
    }
    static Color fluidColor(Building build){
        return build.liquids!=null && build.liquids.current()!=null && build.liquids.currentAmount()>.001f
            ?build.liquids.current().color:empty;
    }
    // Borrow the existing 2D texture. Never process commands or own the framebuffer.
    private Texture display(Building build){
        if(Vars.renderer!=null && !Vars.renderer.drawDisplays)return null;
        if(build instanceof CanvasBuild canvas && canvas.texture!=null && !canvas.texture.isDisposed()){
            shader.setUniformf("u_region",0f,0f,1f,1f);
            return canvas.texture;
        }
        if(!(build instanceof LogicDisplayBuild panel) || panel.rootDisplay==null || panel.rootDisplay.buffer==null)
            return null;
        Texture tex=panel.rootDisplay.buffer.getTexture();
        if(tex==null || tex.isDisposed() || tex.width<1 || tex.height<1)return null;
        // A pixmap runs top-to-bottom, the logic framebuffer bottom-to-top.
        if(panel instanceof TileableLogicDisplayBuild tile && tile.tile!=null &&
           tile.block instanceof TileableLogicDisplay type){
            float x=32f*(tile.tile.x-tile.originX)-type.frameSize;
            float y=32f*(tile.tile.y-tile.originY)-type.frameSize;
            shader.setUniformf("u_region",x/tex.width,(y+32)/tex.height,32f/tex.width,-32f/tex.height);
        }else shader.setUniformf("u_region",0f,1f,1f,-1f);
        return tex;
    }
    static boolean omit(Binding b,Glb.Node n,Glb.Part p){
        return b.belts!=null && !b.belts.stack && "Signal".equals(p.name) &&
            (n.name.equals("Ports5") || n.name.equals("Ports3") || n.name.equals("Ports9"));
    }
    static int role(Binding b,String name){
        if(b.indicator!=Indicator.none && b.indicatorMaterial.equals(name))return 3;
        if((!b.item.isEmpty() && b.item.equals(name)) || (!b.liquid.isEmpty() && b.liquid.equals(name)))return 2;
        return !b.team.isEmpty() && b.team.equals(name)?1:0;
    }
    static void accent(Binding b,Building build,Glb.Part p,Color out){
        if(b.indicator!=Indicator.none && b.indicatorMaterial.equals(p.name)){
            if(b.indicator==Indicator.lamp && build instanceof LightBuild lamp){
                int rgb=lamp.color;
                float gain=(.19f+.81f*Mathf.clamp(lamp.efficiency))/255f;
                out.set((rgb>>>24)*gain,((rgb>>>16)&255)*gain,((rgb>>>8)&255)*gain,1);
            }else if(b.indicator==Indicator.door){
                if(open(build))out.set(.46f,1f,.62f,1);
                else out.set(1f,.39f,.32f,1);
            }else{
                float gain=.26f+.74f*b.indicator.level(build);
                out.set(gain*p.rgba[0],gain*p.rgba[1],gain*p.rgba[2],1);
            }
        }else if(build!=null && b.item.equals(p.name))out.set(itemColor(build));
        else if(build!=null && b.liquid.equals(p.name))out.set(fluidColor(build));
        else out.set(p.rgba[0],p.rgba[1],p.rgba[2],1);
    }
    private static boolean visible(Camera3D camera,Instance obj){
        Binding b=obj.binding;
        float span=obj.size*b.scale;
        float h=span*(b.glb.maxY-b.glb.minY)/b.glb.span;
        // Bound the complete footprint after arbitrary yaw, including rotating
        // assemblies and payloads moving beyond the deck's local origin.
        float margin=b.payloadDeck>0?1.8f:b.mount>=0 || b.animated || b.stroke!=null?1.3f:.76f;
        float half=Math.max(obj.size,span)*margin+.12f;
        return SceneCamera.visible(camera,obj.x,h*.5f,obj.z,half,h*.5f+.25f+
            (b.payloadDeck>0?obj.size*1.5f:b.hammer>=0 || b.stroke!=null?span*.45f:0));
    }
    private void drawNode(Binding b,Building build,Glb.Node n){
        drawNode(b,build,n,shader,false);
    }
    void previewNode(Binding b,Glb.Node n,Shader shader){
        // A plan has no animated BeltMotion pass. Keep the GLB's painted arrows.
        drawNode(b,null,n,shader,b.belts!=null && !b.belts.stack && !b.belts.pipe && !b.belts.duct);
    }
    private void drawNode(Binding b,Building build,Glb.Node n,Shader shader,boolean showSignals){
        if(batch.add(b,build,n,showSignals))return;
        shader.setUniformMatrix4("u_model",n.world.val);
        shader.setUniformMatrix4("u_normal",n.uniform?n.world.val:normal.set(n.world).inv().tra().val);
        if(n==b.display){
            Texture texture=build==null?null:display(build);
            try{
                if(texture==null)shader.setUniformf("u_rgb",.081f,.13f,.176f);
                else shader.setUniformf("u_rgb",1f,1f,1f);
                (texture==null?white:texture).bind(0);
                for(Glb.Part p:n.parts)p.mesh.render(shader,Gl.triangles,0,p.count);
            }finally{shader.setUniformf("u_region",0f,0f,0f,0f);}
            return;
        }
        for(Glb.Part p:n.parts){
            if(!showSignals && omit(b,n,p))continue;
            int role=role(b,p.name);
            if(role>=2){
                accent(b,build,p,accent);
                shader.setUniformf("u_rgb",accent.r,accent.g,accent.b);
            }else if(role==1 && build!=null && build.team!=null){
                Color c=build.team.color;
                shader.setUniformf("u_rgb",c.r,c.g,c.b);
            }else shader.setUniformf("u_rgb",p.rgba[0],p.rgba[1],p.rgba[2]);
            (p.texture==null?white:p.texture).bind(0);
            p.mesh.render(shader,Gl.triangles,0,p.count);
        }
    }
    private void drawSection(Binding b,Building build,Glb.Node node){
        node.world.set(base).mul(node.local);
        drawNode(b,build,node);
    }
    private void model(Binding b,Building build,float x,float z,float size,float lift){
        if(b.belts!=null){
            b.placement(base,x,z,size,build==null?0:build.rotation);
            base.val[13]+=lift;
            drawSection(b,build,b.belts.section(build));
            if(b.belts.pipe && build instanceof mindustry.world.blocks.liquid.Conduit.ConduitBuild pipe){
                if(pipe.capped)drawSection(b,build,b.belts.cap(true));
                if(pipe.backCapped && (Belts.ports(build)&4)!=0)drawSection(b,build,b.belts.cap(false));
            }
            if(b.belts.duct && build instanceof Duct.DuctBuild duct){
                if(duct.capped)drawSection(b,build,b.belts.cap(true));
                if(duct.backCapped && (Belts.ports(build)&4)!=0)drawSection(b,build,b.belts.cap(false));
            }
            if(b.belts.stack) drawSection(b,build,b.belts.marker(build));
            return;
        }
        b.pose(base,x,z,size,build==null?0:build.rotation,b.progress(build),Time.time/60f,build);
        for(Glb.Node n:b.glb.nodes){
            if(n.parts==null || n==b.gate && open(build))continue;
            n.world.val[13]+=lift;
            drawNode(b,build,n);
        }
    }
    // Read the payload's native interpolated coordinates without calling updatePayload().
    private float offset(float delta,Instance obj){
        return Mathf.clamp(delta/(Vars.tilesize*obj.build.block.size),-.5f,.5f)*obj.size;
    }
    void flush(Camera3D camera){
        lastVisible=lastSkipped=0;
        if(count==0)return;
        try{
            batch.begin(camera);
            shader.bind();
            Atmosphere.bind(camera,shader);
            shader.setUniformMatrix4("u_camera",camera.combined.val);
            shader.setUniformi("u_base",0);
            shader.setUniformf("u_region",0f,0f,0f,0f);
            for(int i=0;i<count;i++){
                Instance obj=queue.get(i);
                obj.visible=visible(camera,obj);
                if(!obj.visible){lastSkipped++;continue;}
                lastVisible++;
                Binding b=obj.binding;
                Building build=obj.build;
                try{
                    model(b,build,obj.x,obj.z,obj.size,0);
                    if(b.payloadDeck>0 && build instanceof PayloadConveyorBuild conveyor &&
                       conveyor.item instanceof BuildPayload payload && payload.build!=null){
                        Building carried=payload.build;
                        Binding cargo=blocks.get(carried.block.name);
                        if(cargo!=null){
                            float scale=carried.block.size*obj.size/build.block.size;
                            model(cargo,carried,obj.x+offset(payload.x()-build.x,obj),
                                obj.z-offset(payload.y()-build.y,obj),scale,b.payloadDeck*obj.size);
                        }
                    }
                }catch(RuntimeException ex){
                    if(blocks.values().remove(b))Log.warn("Dimension model disabled: @",ex.toString());
                }
            }
            batch.draw(camera);
            boolean moving=false;
            for(int i=0;i<count;i++){
                Instance obj=queue.get(i);
                if(!obj.visible)continue;
                if(obj.binding.payloadDeck>0 && obj.build instanceof PayloadConveyorBuild c &&
                    c.item instanceof UnitPayload payload && payload.unit!=null){
                    if(!moving){motion.begin(camera);moving=true;}
                    float k=Mathf.clamp(payload.size()/(obj.build.block.size*Vars.tilesize),.16f,.66f)*obj.size;
                    float px=obj.x+offset(payload.x()-c.x,obj),pz=obj.z-offset(payload.y()-c.y,obj);
                    float deck=obj.size*obj.binding.payloadDeck;
                    if(!units.payload(camera,payload.unit,px,deck+.01f,pz,payload.rotation(),k)){
                        motion.pose(px,deck+.2f*k,pz,payload.rotation(),k);
                        motion.silhouette(payload.unit,false);
                    }
                }
                if(obj.binding.belts==null || obj.binding.belts.pipe) continue;
                if(!moving){motion.begin(camera);moving=true;}
                motion.draw(obj,!(camera instanceof SceneCamera c) || c.detailed(obj.x,obj.z));
            }
            for(Instance start:bridges.values()){
                Instance end=link(start.build);
                if(end==null || start==end)continue;
                if(!moving){motion.begin(camera);moving=true;}
                motion.bridge(start,end);
            }
            if(grid.pending()){
                if(!moving){motion.begin(camera);moving=true;}
                grid.draw(motion);
            }
            if(moving)motion.flush();
        }finally{
            batch.clear();
            grid.clear();
            bridges.clear();
            for(int i=0;i<count;i++)queue.get(i).build=null;
            count=0;
        }
    }
    void dispose(){
        batch.dispose();
        units.dispose();
        ores.dispose();
        motion.dispose();
        for(Glb g:cache.values())g.dispose();
        if(shader!=null)shader.dispose();
        if(white!=null)white.dispose();
        queue.clear();blocks.clear();cache.clear();count=0;shader=null;white=null;
    }
}
