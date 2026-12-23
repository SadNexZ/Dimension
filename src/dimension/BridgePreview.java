package dimension;

import arc.math.geom.Point2;
import arc.struct.IntMap;
import mindustry.Vars;
import mindustry.entities.units.BuildPlan;
import mindustry.world.Block;
import mindustry.world.blocks.distribution.DirectionBridge;
import mindustry.world.blocks.distribution.ItemBridge;
import java.util.ArrayList;
import static arc.math.geom.Geometry.d4x;
import static arc.math.geom.Geometry.d4y;
import static dimension.Holograms.*;

// Compute projected connections without configuring any building or editing a plan.
final class BridgePreview {
    static final class Span {
        Block type;
        int x,y,tx,ty,state;
    }
    private final ArrayList<Span> spans=new ArrayList<>();
    private final IntMap<Item> nodes=new IntMap<>(),queued=new IntMap<>();
    private Item focus;
    private boolean changed;
    private int previous;
    int count,reach;
    Span get(int i){return spans.get(i);}

    static int range(Block block){
        if(block instanceof ItemBridge b)return b.range;
        if(block instanceof DirectionBridge b)return b.range;
        return 0;
    }
    void clear(){
        nodes.clear();
        queued.clear();
        focus=null;
        reach=count=0;
        changed=false;
    }
    void add(Item item,BuildPlan source,boolean selected){
        if(range(source.block)<=0)return;
        item.plan.config=source.config;
        if(selected){
            focus=item;
            reach=range(source.block);
        }
        if(item.state!=INVALID)nodes.put(Point2.pack(source.x,source.y),item);
    }
    private void span(Block type,int x,int y,int tx,int ty,int state){
        if(x==tx && y==ty)return;
        if(count==spans.size())spans.add(new Span());
        Span s=spans.get(count++);
        if(s.type!=type || s.x!=x || s.y!=y || s.tx!=tx || s.ty!=ty || s.state!=state)changed=true;
        s.type=type;s.x=x;s.y=y;s.tx=tx;s.ty=ty;s.state=state;
    }
    private boolean planned(Block type,int x,int y){
        var other=nodes.get(Point2.pack(x,y));
        return other!=null && other.plan.block==type;
    }
    private void configured(Item item,ItemBridge bridge,int x,int y){
        var p=item.plan;
        if(!bridge.positionsValid(p.x,p.y,x,y))return;
        if(!planned(bridge,x,y)){
            var existing=Vars.world.build(x,y);
            if(!(existing instanceof ItemBridge.ItemBridgeBuild end) || end.block!=bridge ||
                end.team!=Vars.player.team() || end.link==Point2.pack(p.x,p.y))return;
        }
        span(bridge,p.x,p.y,x,y,item.state);
    }
    private void automatic(Item item,ItemBridge bridge){
        var p=item.plan;
        Item prior=queued.get(bridge.id);
        if(item.state==QUEUED)queued.put(bridge.id,item);
        if(prior!=null){
            // While paused, the previous support may still be in the player's queue.
            var start=prior.plan;
            if(start.config==null && bridge.positionsValid(start.x,start.y,p.x,p.y) &&
                Math.abs(start.x-p.x)+Math.abs(start.y-p.y)>1)
                span(bridge,start.x,start.y,p.x,p.y,item.state);
            return;
        }
        var last=bridge.lastBuild;
        if(last==null || last.tile==null || last.team!=Vars.player.team() ||
            Vars.world.build(last.tile.x,last.tile.y)!=last)return;
        // This is the same free endpoint chosen by ItemBridge.drawPlace / playerPlaced.
        var start=bridge.findLink(p.x,p.y);
        if(start!=null && Math.abs(start.x-p.x)+Math.abs(start.y-p.y)>1)
            span(bridge,start.x,start.y,p.x,p.y,item.state);
    }
    private void directed(Item item,DirectionBridge bridge){
        var p=item.plan;
        int rot=p.rotation&3;
        // The first matching endpoint along the output wins. Incoming endpoints
        // must face the new support. Other planned sources find it on their turn.
        for(int dir=0;dir<4;dir++){
            boolean output=dir==rot;
            int dx=d4x(dir),dy=d4y(dir);
            for(int i=1;i<=bridge.range;i++){
                int x=p.x+dx*i,y=p.y+dy*i;
                boolean pending=planned(bridge,x,y);
                var b=Vars.world.build(x,y);
                if(!pending && (!(b instanceof DirectionBridge.DirectionBridgeBuild) ||
                    b.block!=bridge || b.team!=Vars.player.team()))continue;
                if(output){
                    if(item==focus)reach=i;
                    span(bridge,p.x,p.y,x,y,item.state);
                }else if(!pending && b.rotation==((dir+2)&3)){
                    span(bridge,x,y,p.x,p.y,item.state);
                }
                break;
            }
        }
    }
    boolean resolve(Holograms layer){
        if(nodes.size>0)for(int i=0;i<layer.count;i++){
            Item item=layer.get(i);
            BuildPlan p=item.plan;
            if(item.state==INVALID)continue;
            if(p.block instanceof ItemBridge bridge){
                if(p.config instanceof Point2 delta)configured(item,bridge,p.x+delta.x,p.y+delta.y);
                else if(p.config instanceof Integer pos && pos!=-1)
                    configured(item,bridge,Point2.x(pos),Point2.y(pos));
                if(item.state==QUEUED || item==focus && !plannedTarget(item,layer))automatic(item,bridge);
            }else if(p.block instanceof DirectionBridge bridge)directed(item,bridge);
        }
        changed|=count!=previous;
        previous=count;
        return changed;
    }
    // An explicit line or schematic already supplies its links as Point2 offsets.
    private boolean plannedTarget(Item item,Holograms layer){
        for(int i=0;i<layer.count;i++){
            var p=layer.get(i).plan;
            if(p.block==item.plan.block && p.config instanceof Point2 delta &&
               p.x+delta.x==item.plan.x && p.y+delta.y==item.plan.y)return true;
        }
        return false;
    }
    void guides(PlanGuides guides,float alpha){
        if(focus!=null){
            var p=focus.plan;
            if(p.block instanceof DirectionBridge)guides.bridgeRay(p.x,p.y,p.rotation,reach,alpha);
            else for(int dir=0;dir<4;dir++)guides.bridgeRay(p.x,p.y,dir,reach,alpha);
        }
        for(int i=0;i<count;i++){
            Span s=get(i);
            guides.bridgeLink(s.x,s.y,s.tx,s.ty,alpha);
        }
    }
}
