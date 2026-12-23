package dimension;

import arc.Core;
import arc.graphics.g2d.TextureRegion;
import arc.math.geom.Point2;
import mindustry.world.Block;
import mindustry.world.Tile;
import mindustry.world.blocks.environment.Floor;
import java.util.IdentityHashMap;

// floor blending
final class GroundEdges {
    private static final TextureRegion[][] none=new TextureRegion[0][];
    private final IdentityHashMap<Block,TextureRegion[][]> cache=new IdentityHashMap<>();
    private final TextureRegion[] masks=new TextureRegion[8];
    private final int[] order=new int[8];

    private TextureRegion[][] sheet(Floor floor){
        Block group=floor.blendGroup==null?floor:floor.blendGroup;
        TextureRegion[][] grid=cache.get(group);
        if(grid!=null)return grid;
        String name=group.name+"-edge";
        grid=none;
        if(Core.atlas.has(name)){
            TextureRegion r=Core.atlas.find(name);
            if(r.width>=3 && r.width==r.height && r.width%3==0)
                grid=r.split(r.width/3,r.height/3);
        }
        cache.put(group,grid);
        return grid;
    }

    // Valid until the next collect(). Both ground paths use the same mask order.
    TextureRegion mask(int i){return masks[i];}

    int collect(Tile tile){return collect(tile,false);}
    private int collect(Tile tile,boolean bank){
        Floor base=tile.floor();
        if(!base.drawEdgeIn)return 0;
        int n=0,priority=base.realBlendId(tile);
        for(Point2 dir:arc.math.geom.Geometry.d8){
            Tile neighbor=tile.nearby(dir);
            if(neighbor==null)continue;
            Floor other=neighbor.floor();
            if(other==base || !other.drawEdgeOut || (bank && WaterSurface.isWater(other)))continue;
            boolean differentLayer=other.cacheLayer!=base.cacheLayer;
            if(differentLayer){
                if(other.cacheLayer==null || base.cacheLayer==null ||
                   other.cacheLayer.id<=base.cacheLayer.id)continue;
            }else if(other.realBlendId(neighbor)<=priority && sheet(base)!=none)continue;
            TextureRegion[][] grid=sheet(other);
            if(grid==none)continue;
            // Match Floor.drawBlended: stable content ID order, then d8 order.
            int key=(differentLayer?other.cacheLayer.id<<16:0)+other.id;
            int k=n++;
            while(k>0 && order[k-1]>key){
                order[k]=order[k-1];
                masks[k]=masks[k-1];
                k--;
            }
            order[k]=key;
            // Atlas rows grow down; map Y grows up.
            masks[k]=grid[1-dir.x][1+dir.y];
        }
        return n;
    }

    void draw(Geometry geo,Tile tile){
        draw(geo,tile,false);
    }
    void draw(Geometry geo,Tile tile,boolean bank){
        int n=collect(tile,bank);
        for(int i=0;i<n;i++)geo.top(tile.x,0,-tile.y,1,masks[i],-1);
    }
}
