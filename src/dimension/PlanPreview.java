package dimension;

import arc.Core;
import arc.graphics.Color;
import arc.graphics.g2d.Draw;
import arc.graphics.g2d.Lines;
import arc.math.geom.Point2;
import arc.math.geom.Vec2;
import arc.struct.IntSet;
import mindustry.Vars;
import mindustry.core.World;
import mindustry.entities.units.BuildPlan;
import mindustry.gen.Building;
import mindustry.input.Binding;
import mindustry.input.PlaceMode;
import mindustry.input.Placement;
import mindustry.world.Block;
import mindustry.world.blocks.defense.*;
import mindustry.world.blocks.defense.turrets.BaseTurret;
import mindustry.world.blocks.distribution.MassDriver;
import mindustry.world.blocks.power.PowerNode;
import mindustry.world.blocks.units.RepairTurret;
import static dimension.Holograms.*;

/** Read DesktopInput's selection and plans. All placement and removal commands stay in the game. */
final class PlanPreview {
    private final Dimension.View view;
    final PlanGuides guides;
    final Holograms ghosts=new Holograms();
    private final Vec2 mouse=new Vec2();
    private final IntSet marked=new IntSet();
    private final BuildPlan cursor=new BuildPlan();
    int startX,startY,endX,endY,targets,ranges;
    boolean removing;
    PlanPreview(Dimension.View view){
        this.view=view;
        guides=new PlanGuides(view);
    }
    private boolean pick(){
        return view.ground(Core.input.mouseX(),Core.input.mouseY(),Core.graphics.getWidth(),Core.graphics.getHeight(),mouse);
    }
    private void plan(BuildPlan p,boolean queued,boolean arrow){
        Block block=p.block;
        if(p.breaking || block==null)return;
        float offset=block.offset/Vars.tilesize;
        // A bridge can cross the screen while one of its supports is just outside it.
        float extent=Math.max(block.size,BridgePreview.range(block));
        if(!view.cam.visible(p.x+offset,block.size*.5f,-p.y-offset,extent,block.size))return;
        int state=queued?QUEUED:view.input.validPlace(p.x,p.y,block,p.rotation,p==view.input.splan?p:null)?PLACING:INVALID;
        ghosts.add(view.models.blocks.get(block.name),p,state,arrow);
    }
    private void place(float opacity,boolean hud){
        var input=view.input;
        for(var p:Vars.player.unit().plans)if(p!=input.splan)plan(p,true,false);
        for(var p:input.selectPlans)plan(p,false,false);
        if(!hud && input.mode!=PlaceMode.breaking){
            if(input.splan!=null)plan(input.splan,false,true);
            else if(input.mode==PlaceMode.placing && input.block!=null && input.linePlans.any()){
                for(int i=0;i<input.linePlans.size;i++)
                    plan(input.linePlans.get(i),false,i==input.linePlans.size-1);
            }else if(input.block!=null && input.isPlacing() && pick()){
                Block b=input.block;
                plan(cursor.set(World.toTile(mouse.x-b.offset),World.toTile(mouse.y-b.offset),input.rotation,b),false,true);
            }
        }
        ghosts.draw(view,opacity);
        float edge=opacity*(2-opacity);
        ghosts.bridges.guides(guides,edge);
        for(int i=0;i<ghosts.count;i++){
            Item g=ghosts.get(i);
            boolean fallback=g.model==null || ghosts.drawn==0;
            guides.footprint(g.x,g.y,g.plan.block.size,colors[g.state],edge,fallback);
            if(g.arrow)guides.arrow(g.x,g.y,g.plan.block.size,g.plan.rotation,g.state!=INVALID,edge);
        }
        if(!hud && input.mode!=PlaceMode.breaking){
            BuildPlan active=input.splan!=null?input.splan:
                (input.block!=null && input.isPlacing() && input.linePlans.isEmpty()?cursor:null);
            if(active!=null && active.block!=null){
                float off=active.block.offset/Vars.tilesize;
                range(active.block,null,active.x+off,active.y+off,edge*.85f);
            }
        }
    }
    private void range(Block block,Building build,float x,float y,float alpha){
        if(block==null || alpha<=0)return;
        float tile=Vars.tilesize,r=0;
        Color color=PlanGuides.accentColor();
        if(block instanceof BaseTurret t){
            r=t.range/tile;
            color=build!=null && build.team!=null?build.team.color:colors[PLACING];
        }else if(block instanceof MendProjector m){
            r=(build instanceof MendProjector.MendBuild mb?mb.range():m.range)/tile;
            color=PlanGuides.healColor();
        }else if(block instanceof OverdriveProjector o){
            r=(build instanceof OverdriveProjector.OverdriveBuild ob?ob.range():o.range)/tile;
            color=PlanGuides.boostColor();
        }else if(block instanceof RegenProjector rp){
            guides.rangeSquare(x,y,rp.range,PlanGuides.healColor(),alpha);
            ranges++;
            return;
        }else if(block instanceof ForceProjector f){
            r=(build instanceof ForceProjector.ForceBuild fb?fb.realRadius():f.radius)/tile;
            color=PlanGuides.shieldColor();
        }else if(block instanceof BaseShield s){
            r=(build instanceof BaseShield.BaseShieldBuild sb?sb.radius():s.radius)/tile;
            color=PlanGuides.shieldColor();
        }else if(block instanceof RepairTurret rt){
            r=rt.repairRadius/tile;
            color=PlanGuides.healColor();
        }else if(block instanceof PowerNode pn){
            r=pn.laserRange;
            color=PlanGuides.boostColor();
        }else if(block instanceof MassDriver md){
            r=md.range/tile;
        }
        if(r>.1f && Float.isFinite(r)){
            guides.rangeCircle(x,y,r,color,alpha);
            ranges++;
        }
    }
    private void select(boolean hud){
        var input=view.input;
        Building selected=input.config!=null && input.config.isShown()?input.config.getSelected():null;
        if(selected!=null && selected.isValid() && selected.team==Vars.player.team())
            range(selected.block,selected,selected.x/Vars.tilesize,selected.y/Vars.tilesize,.82f);
        if(!hud && input.block==null && input.mode==PlaceMode.none && pick()){
            Building hovered=Vars.world.buildWorld(mouse.x,mouse.y);
            if(hovered!=null && hovered!=selected && hovered.team==Vars.player.team())
                range(hovered.block,hovered,hovered.x/Vars.tilesize,hovered.y/Vars.tilesize,.72f);
        }
    }
    private void target(int x,int y,Block b,float edge,boolean outline){
        if(b==null || !marked.add(Point2.pack(x,y)))return;
        float offset=b.offset/Vars.tilesize;
        guides.remove(x+offset,y+offset,b.size,edge,outline || b.size>1);
        targets++;
    }
    private boolean intersects(int x,int y,Block block){
        int l=x-(block.size-1)/2,d=y-(block.size-1)/2;
        return l<=Math.max(startX,endX) && d<=Math.max(startY,endY) &&
            l+block.size>Math.min(startX,endX) && d+block.size>Math.min(startY,endY);
    }
    private void plannedRemoval(BuildPlan plan,float edge){
        if(plan.breaking){
            var t=Vars.world.tileBuilding(plan.x,plan.y);
            if(t!=null && view.cam.inRange(t.x,-t.y,t.block().size))target(t.x,t.y,t.block(),edge,true);
        }else if(removing && plan.block!=null && intersects(plan.x,plan.y,plan.block)){
            target(plan.x,plan.y,plan.block,edge,true);
        }
    }
    private void remove(float fill){
        var input=view.input;
        // Keep the outline legible over the filled cells. 100% transparency hides both.
        float t=1-fill,edge=1-t*t*t*t*t*t;
        if(input.mode==PlaceMode.breaking && pick()){
            startX=input.selectX;startY=input.selectY;
            int x=World.toTile(mouse.x),y=World.toTile(mouse.y);
            // DesktopInput passes 100 or the schematic limit to removeSelection in 160.9.
            int limit=Binding.schematicSelect.value!=null && Core.input.keyDown(Binding.schematicSelect)
                ?Vars.maxSchematicSize:100;
            var bounds=Placement.normalizeArea(startX,startY,x,y,input.rotation,false,limit);
            int l=bounds.x,d=bounds.y,r=bounds.x2,u=bounds.y2;
            endX=x<startX?l:r;endY=y<startY?d:u;
            removing=true;
            guides.area(startX,startY,endX,endY,fill,edge);
            for(int j=Math.max(d,0);j<=Math.min(u,Vars.world.height()-1);j++){
                for(int i=Math.max(l,0);i<=Math.min(r,Vars.world.width()-1);i++){
                    var tile=Vars.world.tileBuilding(i,j);
                    if(tile!=null && !marked.contains(tile.pos()) && input.validBreak(tile.x,tile.y))
                        target(tile.x,tile.y,tile.block(),edge,false);
                }
            }
            for(var p:Vars.player.team().data().plans)
                if(p.block!=null && intersects(p.x,p.y,p.block))target(p.x,p.y,p.block,edge,true);
        }
        for(var p:Vars.player.unit().plans)plannedRemoval(p,edge);
        for(var p:input.selectPlans)if(p.breaking)plannedRemoval(p,edge);
        if(removing)guides.ends(startX,startY,endX,endY,edge);
    }
    void draw(){
        removing=false;targets=ranges=0;
        marked.clear();ghosts.clear();
        if(view.input==null || Vars.player==null || Vars.player.dead() || Core.scene.hasDialog())return;
        boolean hud=Core.scene.hasMouse() || CameraControls.hudBusy();
        float hologram=(100-GraphicsOptions.ghostTransparency())*.01f;
        float removal=(100-GraphicsOptions.removalTransparency())*.01f;
        if(hologram>0)place(hologram,hud);
        if(removal>0)remove(removal);
        select(hud);
        Draw.color();
        Lines.stroke(1);
    }
    void dispose(){ghosts.dispose();}
}
