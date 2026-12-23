package dimension;

import arc.graphics.Mesh;
import arc.graphics.VertexAttribute;
import arc.math.Mathf;
import arc.math.geom.Vec3;

/** Reusable unit sphere. The dual of an icosphere tiles it with hexagons
 * and twelve pentagons, with no texture seam or pinching at the poles. */
final class ShieldMesh {
    static final int STRIDE=5;
    private static final VertexAttribute[] layout={
        new VertexAttribute(3,"a_point"),new VertexAttribute(2,"a_cell")
    };
    private final float[] data;
    private int at;
    private ShieldMesh(int vertices){data=new float[vertices*STRIDE];}
    private Mesh upload(){
        if(at!=data.length)throw new IllegalStateException("incomplete shield mesh");
        Mesh result=new Mesh(true,at/STRIDE,0,layout);
        result.setVertices(data);
        return result;
    }
    private void vertex(Vec3 p,float distance,float seed){
        data[at++]=p.x;data[at++]=p.y;data[at++]=p.z;
        data[at++]=distance;data[at++]=seed;
    }
    private static Vec3 mid(Vec3 a,Vec3 b){return new Vec3(a).add(b).nor();}
    private void sector(Vec3 center,Vec3 left,Vec3 corner,Vec3 right){
        // All the wedges belonging to one cell share a phase. The distance
        // interpolates from 1 at the centre to 0 at the six outer edges.
        int hash=TerrainMesh.hash(Math.round(193*center.x)+811*Math.round(193*center.y),Math.round(193*center.z));
        float seed=(hash&1023)/1023f;
        vertex(center,1,seed);vertex(left,0,seed);vertex(corner,0,seed);
        vertex(center,1,seed);vertex(corner,0,seed);vertex(right,0,seed);
    }
    private void split(Vec3 a,Vec3 b,Vec3 c,int level){
        Vec3 ab=mid(a,b),bc=mid(b,c),ca=mid(c,a);
        if(level>0){
            split(a,ab,ca,level-1);split(ab,b,bc,level-1);
            split(ca,bc,c,level-1);split(ab,bc,ca,level-1);
        }else{
            Vec3 m=new Vec3(a).add(b).add(c).nor();
            sector(a,ab,m,ca);
            sector(b,bc,m,ab);
            sector(c,ca,m,bc);
        }
    }
    static Mesh sphere(int level){
        float g=(1+Mathf.sqrt(5f))*.5f;
        Vec3[] v={new Vec3(-1,g,0),new Vec3(1,g,0),new Vec3(-1,-g,0),new Vec3(1,-g,0),
            new Vec3(0,-1,g),new Vec3(0,1,g),new Vec3(0,-1,-g),new Vec3(0,1,-g),
            new Vec3(g,0,-1),new Vec3(g,0,1),new Vec3(-g,0,-1),new Vec3(-g,0,1)};
        for(var p:v)p.nor();
        int[] faces={0,11,5, 0,5,1, 0,1,7, 0,7,10, 0,10,11,
            1,5,9, 5,11,4, 11,10,2, 10,7,6, 7,1,8,
            3,9,4, 3,4,2, 3,2,6, 3,6,8, 3,8,9,
            4,9,5, 2,4,11, 6,2,10, 8,6,7, 9,8,1};
        var out=new ShieldMesh(20*18*(1<<(level*2)));
        for(int i=0;i<faces.length;i+=3)out.split(v[faces[i]],v[faces[i+1]],v[faces[i+2]],level);
        return out.upload();
    }

    // Separate ground contour for the exact polygon used to intercept bullets.
    // Negative cell coordinates mark the inside, centre and outside of its ribbon.
    static Mesh footprint(int sides){
        var out=new ShieldMesh(sides*12);
        float step=Mathf.pi*2/sides;
        for(int i=0;i<sides;i++){
            var a=new Vec3(Mathf.cos(i*step),0,-Mathf.sin(i*step));
            var b=new Vec3(Mathf.cos((i+1)*step),0,-Mathf.sin((i+1)*step));
            for(int k=-1;k<1;k++){
                out.vertex(a,-2+k,0);out.vertex(b,-2+k,0);out.vertex(b,-1+k,0);
                out.vertex(b,-1+k,0);out.vertex(a,-1+k,0);out.vertex(a,-2+k,0);
            }
        }
        return out.upload();
    }
}
