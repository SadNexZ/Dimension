package dimension;

import arc.graphics.Color;
import arc.math.Mathf;
import arc.struct.IntMap;
import mindustry.core.Renderer;
import mindustry.world.blocks.power.BeamNode;
import mindustry.world.blocks.power.PowerNode;
import dimension.Models.Instance;

// visual energy links
final class GridLinks {
    private final IntMap<Instance> visible=new IntMap<>();
    private final Color tint=new Color();
    private static final Color dim=Color.valueOf("b97c55"), full=Color.valueOf("ffdf80"),
        beam=Color.valueOf("90f5e1");
    int segments;

    void submit(Instance obj){
        var b=obj.build;
        if(b!=null && b.tile!=null && b.power!=null && !b.power.links.isEmpty() && Renderer.laserOpacity>0)
            visible.put(b.pos(),obj);
    }
    boolean pending(){return visible.size>1;}
    void clear(){visible.clear();}

    void draw(Actors batch){
        segments=0;
        for(var start:visible.values()){
            var b=start.build;
            int pos=b.pos();
            var links=b.power.links;
            for(int j=0;j<links.size;j++){
                int dest=links.items[j];
                if(dest<=pos)continue;
                Instance end=visible.get(dest);
                if(end==null || b.team!=end.build.team || !end.build.power.links.contains(pos))continue;
                boolean axial=b.block instanceof BeamNode || end.build.block instanceof BeamNode;
                if(!axial && !(b.block instanceof PowerNode || end.build.block instanceof PowerNode))continue;
                float supply=b.power.graph==null?b.power.status:b.power.graph.getSatisfaction();
                tint.set(dim).lerp(axial?beam:full,Mathf.clamp(supply));
                segment(batch,start,end,(axial?.048f:.031f)*Mathf.clamp(Renderer.laserOpacity));
                segments++;
            }
        }
    }

    private float height(Instance i){
        var b=i.binding;
        return i.size*b.scale*(b.terminal>0?b.terminal:(b.glb.maxY-b.glb.minY)/b.glb.span);
    }


    private void segment(Actors batch,Instance a,Instance b,float r){
        float dx=b.x-a.x,dz=b.z-a.z,dist=Mathf.len(dx,dz);
        if(dist<.01f)return;
        float px=-dz*r/dist,pz=dx*r/dist,ya=height(a),yb=height(b);
        if(batch.used+24*6>batch.data.length)batch.flush();
        for(int i=0;i<4;i++){
            int next=(i+1)&3;
            edge(batch,a,ya,px,pz,r,i);edge(batch,b,yb,px,pz,r,i);edge(batch,b,yb,px,pz,r,next);
            edge(batch,a,ya,px,pz,r,i);edge(batch,b,yb,px,pz,r,next);edge(batch,a,ya,px,pz,r,next);
        }
    }
    private void edge(Actors batch,Instance p,float y,float px,float pz,float r,int side){
        float offset=side==0?1:side==2?-1:0;
        float shade=side==1?1.15f:side==3?.48f:.83f;
        batch.point(p.x+offset*px,y+(side==1?r:side==3?-r:0),p.z+offset*pz,
            tint.r*shade,tint.g*shade,tint.b*shade);
    }
}
