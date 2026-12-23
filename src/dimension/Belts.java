package dimension;

import mindustry.gen.Building;
import mindustry.world.blocks.distribution.Conveyor.ConveyorBuild;
import mindustry.world.blocks.distribution.StackConveyor.StackConveyorBuild;

// dont see belt motion ok?
final class Belts {
    private final Glb.Node[] sections = new Glb.Node[16];
    private final Glb.Node[] markers = new Glb.Node[3];
    final boolean stack,pipe,duct;

    Belts(Glb asset, String kind){
        stack = kind.equals("stack");
        pipe=kind.equals("pipe");
        duct=kind.equals("duct");
        if(pipe || duct){
            markers[0]=find(asset,"Front");
            markers[1]=find(asset,"Back");
        }
        Glb.require(pipe || duct || stack || kind.equals("belt"), "unknown conveyor type");
        for(int i=0;i<16;i++){
            if(stack || (i>=3 && (i&1)!=0)) sections[i]=find(asset,"Ports"+i);
        }
        if(stack) for(int i=0;i<3;i++) markers[i]=find(asset,"State"+i);
    }

    private static Glb.Node find(Glb asset,String name){
        Glb.Node result=null;
        for(var n:asset.nodes){
            if(!n.name.equals(name)) continue;
            Glb.require(result==null && n.parts!=null && n.parent<0,"invalid "+name);
            result=n;
        }
        Glb.require(result!=null,"missing "+name);
        return result;
    }


    static int ports(Building build){
        if(build instanceof StackConveyorBuild s) return s.blendprox & 15;
        if(build instanceof ConveyorBuild c) return ports(c.blendbits,c.blendscly);
        if(build instanceof mindustry.world.blocks.distribution.Duct.DuctBuild d)return ports(d.blendbits,d.yscl);
        if(build instanceof mindustry.world.blocks.liquid.Conduit.ConduitBuild c)return ports(c.blendbits,c.yscl);
        return 5;
    }

    Glb.Node cap(boolean front){return markers[front?0:1];}

    static int ports(int blend,int flip){
        return switch(blend){
            case 1 -> flip<0 ? 3 : 9;
            case 2 -> flip<0 ? 13 : 7;
            case 3 -> 15;
            case 4 -> 11;
            default -> 5;
        };
    }

    Glb.Node section(Building build){
        return section(ports(build));
    }

    Glb.Node section(int mask){
        var node=sections[mask&15];
        return node==null ? sections[5] : node;
    }

    Glb.Node marker(Building build){
        int state=build instanceof StackConveyorBuild s ? s.state : 0;
        return markers[state==1 || state==2 ? state : 0];
    }
}
