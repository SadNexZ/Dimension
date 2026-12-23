package dimension;

import arc.graphics.Color;
import arc.math.Mathf;
import arc.util.Time;
import mindustry.Vars;
import mindustry.gen.Building;
import mindustry.world.Block;
import mindustry.world.blocks.distribution.Conveyor;
import mindustry.world.blocks.distribution.Duct;
import mindustry.world.blocks.distribution.DuctBridge;
import mindustry.world.blocks.distribution.ItemBridge;
import mindustry.world.blocks.distribution.StackConveyor;
import mindustry.world.blocks.liquid.LiquidBridge;
import java.util.WeakHashMap;

// Once, Ernest Hemingway made a bet that he could write the shortest story capable of moving anyone to tears
// After two evenings and 20+ checks, he realized that he wouldnt be able to properly integrate animations into the GBL models
// That shit, give me more AI subscription
final class BeltMotion extends Actors {
    static final Color shoe=Color.valueOf("525766"), lip=Color.valueOf("858a99"),
        rubber=Color.valueOf("242632"), paint=Color.valueOf("b5bacd"),
        brass=Color.valueOf("ffbf64");
    private static final class Drive {float last,phase;}
    private final WeakHashMap<Building,Drive> drives=new WeakHashMap<>();
    final java.util.Map<String,Glb.Part[]> resources=new java.util.HashMap<>();
    private int turn;

    void readResources(arc.files.Fi file){
        Glb.require(file.exists() && file.length()<=33554432,"invalid resource library");
        Glb library=new Glb(file.readBytes(),true);
        try{
            var entries=new java.util.HashMap<String,Glb.Part[]>();
            for(var node:library.nodes){
                Glb.require(node.parent<0 && node.parts!=null && !node.name.isBlank() &&
                    entries.put(node.name,node.parts)==null,"invalid item node");
                int vertices=0;
                for(var p:node.parts)vertices+=p.count;
                Glb.require(vertices>0 && vertices<=1536,"item triangle budget");
            }
            resources.putAll(entries);
        }finally{library.dispose();}
    }


    boolean cargo(String name,float f,float r,float bottom,float diameter,float yaw){
        Glb.Part[] parts=resources.get(name);
        if(parts==null)return false;
        float px=x+size*(c*f+s*r), pz=z+size*(c*r-s*f);
        float cs=Mathf.cos(yaw),sn=Mathf.sin(yaw);
        float ca=c*cs-s*sn,sa=s*cs+c*sn,k=size*diameter;
        for(var part:parts){
            if(used+part.count*6>data.length)flush();
            float[] v=part.batchVertices,col=part.rgba;
            for(int i=0;i<v.length;i+=8){
                float nx=ca*v[i+5]+sa*v[i+7],nz=ca*v[i+7]-sa*v[i+5];
                float light=.55f+.45f*Math.max(0,-.36f*nx+.84f*v[i+6]+.40f*nz);
                point(px+k*(ca*v[i]+sa*v[i+2]),y+size*bottom+k*v[i+1],
                    pz+k*(ca*v[i+2]-sa*v[i]),light*col[0],light*col[1],light*col[2]);
            }
        }
        return true;
    }
    private float from,to;

    float travel(Building b){
        float speed;
        if(b instanceof Conveyor.ConveyorBuild belt && b.block instanceof Conveyor type){
            speed=belt.clogHeat>.5f?0:type.speed;
        }else if(b.block instanceof StackConveyor stack){
            speed=stack.speed;
        }else return 0;
        Drive d=drives.get(b);
        if(d==null){
            d=new Drive();
            d.last=Time.time;
            if(b.enabled)d.phase=(Time.time*speed*b.timeScale()*b.efficiency)%1f;
            drives.put(b,d);
        }
        float dt=Mathf.clamp(Time.time-d.last,0,6);
        d.last=Time.time;
        if(b.enabled && b.efficiency>0)
            d.phase=(d.phase+dt*speed*b.timeScale()*b.efficiency)%1f;
        return d.phase;
    }

    private void vertex(float f,float r,float h,Color col){
        point(x+size*(c*f+s*r),y+h*size,z+size*(c*r-s*f),col.r,col.g,col.b);
    }

    private void path(float t,float r,float h,Color col){
        t=Mathf.clamp(t,from,to);
        if(turn==0)vertex(t-.5f,r,h,col);
        else{
            float a=t*Mathf.halfPi;
            float radius=.5f-turn*r;
            vertex(.5f-radius*Mathf.cos(a),turn*(.5f-radius*Mathf.sin(a)),h,col);
        }
    }

    // Follow the same circular centreline as the Blender rails. Clamp the
    // leading/trailing edge separately so links cross a tile boundary gradually.
    private void band(float a,float b,float w,float l,float r,float h,Color col){
        if(Math.max(a,b)+w<=from || Math.min(a,b)>=to)return;
        if(used+36>data.length)flush();
        path(a,l,h,col);path(a+w,l,h,col);path(b+w,r,h,col);
        path(a,l,h,col);path(b+w,r,h,col);path(b,r,h,col);
    }


    private void arrow(float t,float side){
        float width=.084f, slope=.125f;
        float start=Math.max(0,(from-t-width)/slope);
        float end=Math.min(1,(to-t)/slope);
        while(start<end){
            float next=end;
            float enter=(from-t)/slope,leave=(to-width-t)/slope;
            if(enter>start)next=Math.min(next,enter);
            if(leave>start)next=Math.min(next,leave);
            float a=t+slope*start,b=t+slope*next;
            band(a,b,width,side*.205f*(1-start),side*.205f*(1-next),.201f,paint);
            start=next;
        }
    }

    private void tread(float phase,boolean arrows,boolean detailed){
        if(detailed)for(int i=-1;i<4;i++){
            float t=(i+(phase*4)%1)/4;
            band(t,t,.222f,-.328f,.328f,.183f,shoe);
            // Sloped front of each raised steel cleat.
            if(t+.022f>from && t<to){
                if(used+36>data.length)flush();
                path(t,-.328f,.183f,lip);path(t+.022f,-.328f,.196f,lip);path(t+.022f,.328f,.196f,lip);
                path(t,-.328f,.183f,lip);path(t+.022f,.328f,.196f,lip);path(t,.328f,.183f,lip);
            }
            band(t+.022f,t+.022f,.019f,-.328f,.328f,.196f,rubber);
        }
        if(arrows)for(int i=-1;i<2;i++){
            float t=(i+(phase*2)%1)/2+.044f;
            arrow(t,-1);
            arrow(t,1);
        }
    }

    void draw(Models.Instance obj){draw(obj,true);}
    void draw(Models.Instance obj,boolean detailed){
        Building b=obj.build;
        if(b==null)return;
        float phase=travel(b), angle=b.rotation*90f;
        pose(obj.x,0,obj.z,angle,obj.size);
        if(b instanceof Duct.DuctBuild duct && b.block instanceof Duct type){
            if(duct.current==null)return;
            // Most important.
            float t=ductFraction(duct.progress,type.speed);
            int dir=(duct.recDir-b.rotation)&3;
            float f=.5f*Mathf.lerp(arc.math.geom.Geometry.d4x(dir),1,t);
            float r=-.5f*(1-t)*arc.math.geom.Geometry.d4y(dir);
            if(!detailed || !cargo(duct.current.name,f,r,.195f,.338f,0))
                part(f,.295f,r,.246f,.2f,.246f,.89f,duct.current.color);
            return;
        }
        int ports=Belts.ports(b);
        turn=ports==3?1:ports==9?-1:0;
        from=turn==0 && (ports&4)==0?.16f:0;
        to=(ports&1)==0?.84f:1;
        tread(phase,!obj.binding.belts.stack && (turn!=0 || ports==5),detailed);
        if(b instanceof Conveyor.ConveyorBuild belt){
            for(int i=0;i<belt.len;i++){
                if(belt.ids[i]==null)continue;
                float f=belt.ys[i]-.5f,r=-belt.xs[i]*.5f,yaw=0;
                if(turn!=0){
                    float t=Mathf.clamp(Mathf.atan2(.5f-f,.5f-turn*r)/Mathf.halfPi);
                    yaw=turn*(1-t)*Mathf.halfPi;
                    f=.5f-.5f*Mathf.cos(t*Mathf.halfPi);
                    r=turn*(.5f-.5f*Mathf.sin(t*Mathf.halfPi));
                }
                if(detailed && cargo(belt.ids[i].name,f,r,.206f,.365f,yaw))continue;
                part(f,.274f,r,.244f,.16f,.234f,.86f,belt.ids[i].color);
                if(detailed)part(f,.36f,r,.13f,.017f,.23f,1,metal);
            }
        }else if(b instanceof StackConveyor.StackConveyorBuild stack &&
                 stack.link!=-1 && stack.lastItem!=null){
            var prev=Vars.world.tile(stack.link);
            if(prev==null)return;
            float k=Mathf.clamp(stack.cooldown);
            pose(Mathf.lerp(obj.x,prev.x,k),0,Mathf.lerp(obj.z,-prev.y,k),angle,obj.size);
            part(0,.224f,0,.47f,.048f,.45f,1,metal);
            if(detailed && cargo(stack.lastItem.name,0,0,.248f,.455f,0))return;
            part(0,.36f,0,.414f,.224f,.408f,1,stack.lastItem.color);
            if(detailed)for(int i=-1;i<=1;i+=2)part(i*.136f,.366f,0,.04f,.235f,.421f,1,rubber);
        }
    }
    static float ductFraction(float progress,float speed){
        return Mathf.clamp((progress+1)/(2-1/Math.max(1,speed)));
    }
    void bridge(Models.Instance start,Models.Instance end){
        span(this,start.x,start.z,end.x,end.z,start.build.block,start.build);
    }

    static void span(Actors out,float x,float z,float tx,float tz,Block type,Building source){
        float dx=tx-x,dz=tz-z;
        float length=Mathf.len(dx,dz);
        out.pose(x,0,z,Mathf.angle(dx,-dz),1);
        boolean items=type instanceof DuctBridge || (type instanceof ItemBridge && !(type instanceof LiquidBridge));
        if(items){
            out.part(length/2,.987f,0,length,.124f,.46f,1,rubber);
            for(int j=0;j<=length;j++)out.part(j,1.065f,0,.088f,.042f,.49f,1,lip);
            for(int j=0;j<length;j++){
                for(int sign=-1;sign<=1;sign+=2){
                    out.part(j+.5f,1.048f,sign*.234f,1,.141f,.059f,1,metal);
                    for(int step=0;step<3;step++)
                        out.part(j+.56f-.052f*step,1.059f,sign*(.028f+.054f*step),.087f,.022f,.054f,1,brass);
                }
            }
        }
        for(int i=0;i<2;i++){
            out.part(i*length,.79f,0,.26f,.41f,.26f,1,metal);
        }
        if(items)return;
        out.part(length/2,1,0,length,.18f,.21f,1,source==null?cyan:Models.fluidColor(source));
        for(int side=-1;side<=1;side+=2)
            out.part(length/2,.98f,.127f*side,length+.19f,.17f,.055f,1,lip);
        for(int i=0;i<=length;i++)out.part(i,1,0,.095f,.226f,.35f,1,metal);
    }
    @Override void dispose(){drives.clear();resources.clear();super.dispose();}
}
