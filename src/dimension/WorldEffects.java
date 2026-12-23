package dimension;

import arc.graphics.*;
import arc.graphics.g3d.Camera3D;
import arc.math.Mathf;
import arc.math.geom.Position;
import arc.struct.IntSet;
import arc.util.Log;
import mindustry.Vars;
import mindustry.entities.bullet.*;
import mindustry.gen.*;
import static mindustry.Vars.tilesize;
import static dimension.EffectKinds.Kind;

/** Reprojects the live 2D painter's output in tile coordinates. Depth is tested
 * against the actual 3D terrain, armour and buildings; translucent pixels do not write it. */
final class WorldEffects extends EffectMesh {
    final Models models;
    final EffectCapture capture=new EffectCapture(this);
    final IntSet bullets=new IntSet(),states=new IntSet();
    final SceneVfx detail;
    final UnitNeighborhood neighborhood=new UnitNeighborhood();
    private int quality=2;
    private SceneCamera scene;
    EffectKinds kinds;
    int effectCount,bulletCount,environmentCount,nativeQuads;
    boolean captured,disabled;
    private Kind kind;
    private float base,life,sourceX,sourceY,endHeight,gradientX,gradientY;
    private boolean projectile,fire;
    private Drawc current;
    private int start;

    WorldEffects(Models models){
        this.models=models;
        detail=new SceneVfx(this);
    }
    void install(Camera3D camera){
        if(disabled)return;
        scene=camera instanceof SceneCamera c?c:null;
        quality=scene==null?2:GraphicsOptions.effects();
        if(quality==0){
            capture.restore();
            reset();
            return;
        }
        try{
            if(kinds==null)kinds=new EffectKinds();
            axes(camera);
            capture.install();
        }catch(RuntimeException failure){fail(failure);}
    }
    void fail(RuntimeException failure){
        capture.restore();
        reset();
        disabled=true;
        Log.err("Dimension effects disabled for this view",failure);
    }
    void reset(){
        clear();
        neighborhood.reset();
        effectCount=bulletCount=environmentCount=nativeQuads=0;
        bullets.clear();states.clear();captured=false;current=null;
    }
    float roof(Building build){
        if(build==null || build.block==null)return .045f;
        Models.Binding b=models.blocks.get(build.block.name);
        if(b==null)return build.block.size+.035f;
        return (b.glb.maxY-b.glb.minY)*build.block.size*b.scale/b.glb.span+.035f;
    }
    float terrain(float x,float y){
        return Vars.world==null || Vars.world.tiles==null?.045f:roof(Vars.world.buildWorld(x,y));
    }
    float at(Object p,float fallback){
        if(p instanceof Unit u && !(u instanceof BlockUnitc))return Actors.altitude(u);
        if(p instanceof Building b)return roof(b);
        if(p instanceof Bullet b)return bulletHeight(b);
        return fallback;
    }
    float nearest(float x,float y,float fallback,boolean firing){
        return neighborhood.nearest(x,y,fallback,firing);
    }
    float effectBase(EffectState e,Kind k){
        if(k==Kind.ground)return .056f;
        float h=terrain(e.x,e.y);
        if(k==Kind.block || k==Kind.exhaust)return h;
        if(k==Kind.wave)return .085f;
        if(e.parent instanceof Unit || e.parent instanceof Building || e.parent instanceof Bullet)
            return at(e.parent,h);
        if(e.data instanceof Unit || e.data instanceof Building)return at(e.data,h);
        return switch(k){
            case unit,status,shield,spark -> nearest(e.x,e.y,Math.max(h,.24f),false);
            case muzzle -> nearest(e.x,e.y,Math.max(h,.63f),true);
            case trail -> Math.max(h,.77f);
            case beam -> Math.max(h,.56f);
            default -> h;
        };
    }
    float origin(Bullet b){
        if(b.owner instanceof Unit u && !(u instanceof BlockUnitc))return Actors.altitude(u);
        if(b.owner instanceof Building build)return Math.max(.25f,roof(build)-.085f);
        if(b.shooter instanceof Unit u)return Actors.altitude(u);
        return .72f;
    }
    private static boolean line(BulletType t){
        return t instanceof LaserBulletType || t instanceof ContinuousBulletType || t instanceof PointLaserBulletType
            || t instanceof RailBulletType || t instanceof ShrapnelBulletType || t instanceof SapBulletType;
    }
    float bulletHeight(Bullet b){
        float h=origin(b);
        if(b.type==null || line(b.type))return h;
        float t=Mathf.clamp(b.time/Math.max(1f,b.lifetime));
        if(b.aimX>=0 && b.aimY>=0 && (b.aimX!=0 || b.aimY!=0)){
            float dist=Mathf.dst(b.originX,b.originY,b.aimX,b.aimY);
            if(dist>1){
                float p=Mathf.clamp(Mathf.dst(b.originX,b.originY,b.x,b.y)/dist);
                float goal=terrain(b.aimX,b.aimY);
                if(b.type.collidesAir && !b.type.collidesGround)goal=3.85f;
                else if(!b.type.collidesGround && !b.type.collidesAir)goal=h;
                else goal=Math.max(goal,.38f);
                h=Mathf.lerp(h,goal,p);
                t=p;
            }
        }
        if(b.type instanceof ArtilleryBulletType)h+=t*(1-t)*Math.min(16f,b.type.range*.09f);
        if(b.type instanceof BombBulletType)h=Mathf.lerp(origin(b),.08f,t);
        return h;
    }
    private void slope(float ex,float ey,float end){
        float x=ex-sourceX,y=ey-sourceY,d=x*x+y*y;
        if(d>1 && Float.isFinite(d)){
            gradientX=x/d;gradientY=y/d;endHeight=end;
        }
    }
    boolean accept(Drawc obj){
        if(disabled || quality==0 || used>=CAP*QUAD)return false;
        current=null;
        if(!(obj instanceof EffectState || obj instanceof Bullet || obj instanceof Puddle || obj instanceof Fire ||
            obj instanceof Decal || obj instanceof LaunchCore || obj instanceof LaunchPayload))return false;
        start=used;
        gradientX=gradientY=life=0;
        fire=projectile=false;
        sourceX=obj.x();sourceY=obj.y();
        if(obj instanceof EffectState e){
            kind=kinds.get(e.effect);
            if(kind==Kind.other && e.data instanceof Position)kind=Kind.beam;
            if(kind==Kind.none)return false;
            if(kind==Kind.smoke || kind==Kind.exhaust || kind==Kind.trail || kind==Kind.spark){
                if(quality==1)return false;
                if(scene!=null && scene.active && !scene.inRange(sourceX/tilesize,-sourceY/tilesize,
                    Math.max(4,e.clipSize()/tilesize)))return false;
            }
            base=effectBase(e,kind);
            life=Mathf.clamp(e.time/Math.max(e.lifetime,.0001f));
            switch(kind){
                case smoke,exhaust -> base+=.14f+life*(1.15f+Math.min(2.4f,e.lifetime*.012f));
                case launch -> base+=life*6f;
                case burst -> base+=.13f;
                case status -> base+=.18f+life*.35f;
                case beam -> {
                    if(e.data instanceof Position p)slope(p.getX(),p.getY(),at(p,terrain(p.getX(),p.getY())+.23f));
                }
                default -> {}
            }
            if(e.data instanceof mindustry.world.blocks.payloads.PayloadMassDriver.PayloadMassDriverData freight){
                float atStart=terrain(freight.x,freight.y),atEnd=terrain(freight.ox,freight.oy);
                base=Mathf.lerp(atStart,atEnd,life)+.16f+Mathf.sin(life*Mathf.pi)*1.8f;
            }
            effectCount++;
        }else if(obj instanceof Bullet b){
            projectile=true;
            kind=Kind.trail;
            base=bulletHeight(b);
            if(line(b.type)){
                kind=Kind.beam;
                float r=b.fdata>1?b.fdata:b.type.range;
                float x=b.x+r*Mathf.cosDeg(b.rotation()),y=b.y+r*Mathf.sinDeg(b.rotation());
                if(b.data instanceof Position p){x=p.getX();y=p.getY();}
                else if(b.aimX>0 && b.aimY>0 && Mathf.dst2(b.x,b.y,b.aimX,b.aimY)>1){x=b.aimX;y=b.aimY;}
                slope(x,y,nearest(x,y,Math.max(.38f,terrain(x,y)),false));
            }else slope(b.originX,b.originY,origin(b));
            bulletCount++;
        }else{
            environmentCount++;
            kind=Kind.ground;
            base=obj instanceof Decal?.016f:.037f;
            if(obj instanceof Fire){
                kind=Kind.exhaust;fire=true;
                base=terrain(sourceX,sourceY)+.36f;
            }
            if(obj instanceof LaunchCore || obj instanceof LaunchPayload){
                kind=Kind.launch;
                base=1+((Timedc)obj).fin()*8f;
            }
        }
        current=obj;
        return true;
    }

    void copy(Texture texture,Blending blending,float layer,float[] v,int from,int amount,boolean sprite){
        if(current==null || texture==null || !Float.isFinite(base) || !Float.isFinite(layer))return;
        for(int k=from;k+23<from+amount;k+=24){
            boolean ok=true;
            for(int j=k;j<k+24;j+=6){
                if(!Float.isFinite(v[j]) || !Float.isFinite(v[j+1]) || !Float.isFinite(v[j+3]) || !Float.isFinite(v[j+4])){
                    ok=false;break;
                }
            }
            if(!ok || !quad(texture,blending,layer))continue;
            float x=(v[k]+v[k+12])*.5f,y=(v[k+1]+v[k+13])*.5f;
            boolean facing=sprite && (kind==Kind.smoke || kind==Kind.exhaust || kind==Kind.burst ||
                kind==Kind.status || kind==Kind.spark || kind==Kind.launch);
            float lift=0;
            if(facing){
                float h=Mathf.dst2(v[k],v[k+1],v[k+6],v[k+7]);
                float w=Mathf.dst2(v[k+6],v[k+7],v[k+12],v[k+13]);
                facing=fire || (Math.min(w,h)>.28f*Math.max(w,h) && w<4096f && h<4096f);
                if(facing)lift=Math.min(.93f,Mathf.sqrt(h)/tilesize*.29f);
            }
            for(int i=k;i<k+24;i+=6){
                float wx=v[i],wy=v[i+1];
                float height=base;
                if(gradientX!=0 || gradientY!=0){
                    float t=(wx-sourceX)*gradientX+(wy-sourceY)*gradientY;
                    height=Mathf.lerp(base,endHeight,Mathf.clamp(t));
                }
                if(facing){
                    float dx=(wx-x)/tilesize,dy=(wy-y)/tilesize;
                    vertex(x/tilesize+right.x*dx+up.x*dy,height+lift+right.y*dx+up.y*dy,
                        -y/tilesize+right.z*dx+up.z*dy,v[i+2],v[i+3],v[i+4],v[i+5]);
                }else vertex(wx/tilesize,height,-wy/tilesize,v[i+2],v[i+3],v[i+4],v[i+5]);
            }
            nativeQuads++;
        }
    }
    void endEntity(){
        if(current==null)return;
        if(projectile)bullets.add(current.id());
        if(current instanceof EffectState && used>start)states.add(current.id());
        current=null;
    }
    void draw(Camera3D camera,float x,float z,float radius){
        if(disabled)return;
        if(camera instanceof SceneCamera c && c.effects==0){reset();return;}
        try{
            axes(camera);
            prepare();
            detail.draw(camera,x,z,radius);
            render(camera);
        }catch(RuntimeException ex){fail(ex);}
        finally{clear();}
    }
    @Override void dispose(){
        capture.dispose();
        reset();
        super.dispose();
    }
}
