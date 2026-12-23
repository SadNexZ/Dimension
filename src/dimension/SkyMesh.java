package dimension;

import arc.graphics.Mesh;
import arc.graphics.VertexAttribute;
import arc.math.Mathf;
import arc.math.Rand;
import arc.math.geom.Vec3;
import arc.struct.FloatSeq;
import arc.struct.ShortSeq;
import arc.util.noise.Simplex;
import mindustry.graphics.g3d.PlanetGrid;

/** Direction-space geometry. Use the game's geodesic cells without modifying the shared grids. */
final class SkyMesh {
    record Body(Vec3 axis,float radius){
        Body(float yaw,float altitude,float radius){
            this(new Vec3(-Mathf.sinDeg(yaw)*Mathf.cosDeg(altitude),Mathf.sinDeg(altitude),
                -Mathf.cosDeg(yaw)*Mathf.cosDeg(altitude)).nor(),Mathf.sinDeg(radius));
        }
    }
    static final Body sun=new Body(29,18,4.6f),planet=new Body(-22,25,10.2f),moon=new Body(-139,32,5.6f);
    private static final int STAR=0,WORLD=1,MOON=2,ROCK=3;
    private static final int STRIDE=11;
    private final FloatSeq points=new FloatSeq(29000*STRIDE);
    private final ShortSeq indices=new ShortSeq(54000);
    private final Rand rand=new Rand(39716);
    private final boolean hot;
    private SkyMesh(boolean hot){this.hot=hot;}

    static Mesh create(boolean hot){
        SkyMesh out=new SkyMesh(hot);
        out.globe(sun,4,STAR);
        out.globe(planet,5,WORLD);
        out.globe(moon,4,MOON);
        out.cluster(6,31,1.24f,15);
        out.cluster(72,20,1.35f,16);
        out.cluster(-76,44,1.45f,18);
        out.cluster(132,27,1.6f,19);
        out.cluster(168,16,.68f,9);
        Mesh result=new Mesh(true,out.points.size/STRIDE,out.indices.size,
            new VertexAttribute(4,"a_body"),new VertexAttribute(3,"a_point"),new VertexAttribute(4,"a_ink"));
        result.setVertices(out.points.items,0,out.points.size);
        result.setIndices(out.indices.items,0,out.indices.size);
        return result;
    }
    private void vertex(Body body,Vec3 v,float scale,int color,float shade,float kind){
        Vec3 axis=body.axis;
        points.add(axis.x,axis.y,axis.z,body.radius);
        points.add(v.x*scale,v.y*scale,v.z*scale);
        points.add((color>>16)*shade/255f,((color>>8)&255)*shade/255f,(color&255)*shade/255f,kind);
    }
    private static float field(Vec3 v,int seed,float freq){
        return (float)Simplex.raw3d(seed,v.x*freq,v.y*freq,v.z*freq);
    }
    private void globe(Body body,int level,int kind){
        PlanetGrid grid=PlanetGrid.create(level);
        float[] relief=new float[grid.corners.length];
        for(var c:grid.corners){
            relief[c.id]=kind==STAR?1:1+.009f*field(c.v,54,4)+.003f*field(c.v,42,12);
        }
        for(var t:grid.tiles){
            Vec3 v=t.v;
            float land=field(v,23,1.7f)+.47f*field(v,44,4)+.22f*field(v,17,9);
            float material=kind;
            int color;
            if(kind==STAR){
                color=land<-.50f?0xffab31:land<-.16f?0xffc33e:land<.26f?0xffdc50:land<.54f?0xffed75:0xfff89b;
            }else if(kind==MOON){
                color=land<-.4f?0x5b6884:land<-.12f?0x8894ae:land<.38f?0xa9b8cb:0xd9dfeb;
            }else if(hot){
                color=land<-.37f?0x523946:land<-.19f?0x935043:land<.2f?0xc66a40:land<.61f?0xe29248:0xffbf6c;
                if(land<-.54f){
                    color=land<-.89f?0xff9f24:land<-.71f?0xff5014:0xb12f1c;
                    material=1f+Math.min(.4f,-land-.49f); // molten lowlands on the night side
                }
            }else{
                color=land<-.42f?0x283778:land<-.14f?0x3866a6:land<-.05f?0x66afbe:
                    land<.04f?0xd4b888:land<.39f?0x5d995c:land<.67f?0x92b569:0x9aa5ae;
                if(land>.04f && field(v,72,2.4f)>.38f)color=0x9660b2;
                if(Math.abs(v.y)+land*.10f>.84f || land>.93f)color=0xe6eafa;
            }
            float shade=kind==STAR?1:rand.random(.90f,1.07f);
            int start=points.size/STRIDE;
            for(var c:t.corners)vertex(body,c.v,relief[c.id],color,shade,material);
            for(int i=2;i<t.corners.length;i++)
                indices.add((short)start,(short)(start+i-1),(short)(start+i));
        }
    }
    private void cluster(float yaw,float alt,float radius,int count){
        for(int i=0;i<count;i++){
            float offset=i==0?0:rand.range(11f);
            float size=i==0?radius:radius*(.1f+.55f*rand.nextFloat()*rand.nextFloat());
            rock(new Body(yaw+offset,alt-offset*.34f+(i==0?0:rand.range(2.4f)),size));
        }
    }
    private void rock(Body body){
        PlanetGrid grid=PlanetGrid.create(0);
        Vec3[] shell=new Vec3[grid.tiles.length];
        float tilt=rand.random(360f);
        for(var t:grid.tiles){
            shell[t.id]=new Vec3(t.v).scl(1.19f,.8f,1).scl(rand.random(.77f,1.18f)).rotate(Vec3.Z,tilt);
        }
        Vec3 normal=new Vec3(),side=new Vec3();
        Vec3 light=new Vec3(sun.axis).mulAdd(body.axis,-body.axis.dot(sun.axis)-.12f).add(0,.15f,0).nor();
        int rock=rand.chance(.38)?0xd6ac91:0xbbc5e1;
        for(var face:grid.corners){
            Vec3 a=shell[face.tiles[0].id],b=shell[face.tiles[1].id],c=shell[face.tiles[2].id];
            normal.set(b).sub(a).crs(side.set(c).sub(a)).nor();
            if(normal.dot(a)<0)normal.scl(-1);
            float shade=(.21f+.94f*Math.max(0,normal.dot(light)))*rand.random(.85f,1.05f);
            int first=points.size/STRIDE;
            vertex(body,a,1,rock,shade,ROCK);
            vertex(body,b,1,rock,shade,ROCK);
            vertex(body,c,1,rock,shade,ROCK);
            indices.add((short)first,(short)(first+1),(short)(first+2));
        }
    }
}
