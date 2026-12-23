package dimension;

import arc.files.Fi;
import arc.graphics.g3d.Camera3D;
import mindustry.world.Tile;
import mindustry.world.blocks.environment.Floor;
import java.util.HashMap;
import java.util.Map;

// Each named patch has three meshes and four quarter-turns. Bake lighting
// once per orientation, then stream visible patches in a shared color batch.
final class OreDeposits extends Actors {
    final Map<String,float[][]> patches=new HashMap<>();
    private Tile[] queue=new Tile[64];
    private int count;
    int lastDrawn;

    void read(Fi file){
        Glb.require(file.exists() && file.length()<=33554432,"invalid ore library");
        Glb lib=new Glb(file.readBytes(),true);
        try{
            Map<String,float[][]> entries=new HashMap<>();
            for(var node:lib.nodes){
                String name=node.name;
                Glb.require(node.parent<0 && node.parts!=null && name.matches("ore-[a-z0-9-]+-[012]"),
                    "expected ore-name-variant");
                String key=name.substring(0,name.length()-2);
                int index=(name.charAt(name.length()-1)-'0')*4;
                var variants=entries.computeIfAbsent(key,k->new float[12][]);
                Glb.require(variants[index]==null,"duplicate "+name);
                for(int rot=0;rot<4;rot++)variants[index+rot]=bake(node,rot);
            }
            for(var variants:entries.values())for(var v:variants)Glb.require(v!=null,"missing ore variant");
            patches.putAll(entries);
        }finally{lib.dispose();}
    }

    private static float[] bake(Glb.Node node,int rot){
        int n=0;
        for(var p:node.parts)n+=p.count;
        Glb.require(n>0 && n<=1536,"ore triangle budget");
        float[] dst=new float[n*6];
        int k=0;
        int c=rot==0?1:rot==2?-1:0,s=rot==1?1:rot==3?-1:0;
        for(var part:node.parts){
            float[] v=part.batchVertices;
            for(int j=0;j<v.length;j+=8){
                Glb.require(Math.abs(v[j])<=.5f && Math.abs(v[j+2])<=.5f &&
                    v[j+1]>=0 && v[j+1]<=.36f,"ore outside cell");
                float nx=c*v[j+5]+s*v[j+7],nz=c*v[j+7]-s*v[j+5];
                float light=.54f+.46f*Math.max(0,-.36f*nx+.84f*v[j+6]+.40f*nz);
                dst[k++]=c*v[j]+s*v[j+2];
                dst[k++]=v[j+1];
                dst[k++]=c*v[j+2]-s*v[j];
                for(int ch=0;ch<3;ch++)dst[k++]=part.rgba[ch]*light;
            }
        }
        return dst;
    }

    static int variant(int x,int y){
        int h=x*0x1f1f1f1f ^ y*0x9e3779b9;
        h=(h^(h>>>16))*0x45d9f3b;
        return Math.floorMod(h^(h>>>16),12);
    }

    boolean submit(Tile t,Camera3D camera){
        Floor ore=t.overlay();
        if(ore.wallOre || !patches.containsKey(ore.name))return false;
        if(t.build!=null || !t.block().isAir())return true;
        if(!camera.frustum.containsSphere(t.x,.18f,-t.y,.74f))return true;
        if(count==queue.length)queue=java.util.Arrays.copyOf(queue,count*2);
        queue[count++]=t;
        return true;
    }

    void draw(Camera3D camera){
        lastDrawn=count;
        if(count==0)return;
        begin(camera);
        for(int i=0;i<count;i++){
            Tile t=queue[i];
            queue[i]=null;
            float[] v=patches.get(t.overlay().name)[variant(t.x,t.y)];
            if(used+v.length>data.length)flush();
            for(int j=0;j<v.length;j+=6)
                point(t.x+v[j],v[j+1],v[j+2]-t.y,v[j+3],v[j+4],v[j+5]);
        }
        flush();
        count=0;
    }

    @Override void dispose(){
        patches.clear();
        queue=new Tile[64];
        count=0;
        super.dispose();
    }
}
