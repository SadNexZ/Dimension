package dimension;

import arc.math.Mathf;
import arc.struct.Seq;
import mindustry.gen.*;
import java.util.Arrays;
import static mindustry.Vars.tilesize;

/** Lazy, frame-local index for repeated particle and beam height queries.
 * Uses indices into the original unit list, including its stable tie order. */
final class UnitNeighborhood {
    static final float CELL=tilesize*8f;
    private int[] head=new int[64],next=new int[64];
    private int indexed=-1;
    private float reach;
    void reset(){indexed=-1;}
    private int bucket(int x,int y){
        return (x*73856093 ^ y*19349663)&(head.length-1);
    }
    private void index(Seq<Unit> units){
        if(next.length<units.size){
            int size=Integer.highestOneBit(units.size-1)<<1;
            head=new int[size*2];
            next=new int[size];
        }
        Arrays.fill(head,-1);
        reach=.72f*tilesize;
        for(int i=0;i<units.size;i++){
            Unit u=units.get(i);
            if(u.dead || u instanceof BlockUnitc)continue;
            int k=bucket(Mathf.floor(u.x/CELL),Mathf.floor(u.y/CELL));
            next[i]=head[k];
            head[k]=i;
            reach=Math.max(reach,1.18f*u.hitSize);
        }
        indexed=units.size;
    }
    float nearest(float x,float y,float fallback,boolean firing){
        if(Groups.unit==null || !Float.isFinite(x) || !Float.isFinite(y) ||
            Math.abs(x)>1e8f || Math.abs(y)>1e8f)return fallback;
        var units=Groups.unit.rawSeq();
        if(units.size==0)return fallback;
        if(units.size>32 && indexed!=units.size)index(units);
        // A small group or a modded giant unit costs less to scan directly.
        boolean grid=units.size>32 && reach<4*CELL;
        int left=grid?Mathf.floor((x-reach)/CELL):0,right=grid?Mathf.floor((x+reach)/CELL):0;
        int bottom=grid?Mathf.floor((y-reach)/CELL):0,top=grid?Mathf.floor((y+reach)/CELL):0;
        int match=-1;
        float best=Float.MAX_VALUE;
        for(int j=bottom;j<=top;j++)for(int k=left;k<=right;k++){
            int first=grid?head[bucket(k,j)]:units.size-1;
            for(int i=first;i>=0;i=grid?next[i]:i-1){
                Unit u=units.get(i);
                if(u.dead || u instanceof BlockUnitc || firing && !u.isShooting)continue;
                float d=Mathf.dst2(x,y,u.x,u.y);
                if(d>best || d==best && i>=match)continue;
                float radius=Math.max(tilesize*.72f,u.hitSize*(firing?1.18f:.75f));
                if(d<radius*radius){best=d;match=i;}
            }
        }
        return match<0?fallback:Actors.altitude(units.get(match));
    }
}
