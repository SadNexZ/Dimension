package dimension;

import arc.graphics.*;
import arc.graphics.g2d.TextureRegion;
import arc.math.Mathf;
import mindustry.Vars;
import mindustry.world.Tile;
import java.util.Arrays;
import static dimension.Terrain.*;

/** Mesh scratch space shared across patches. Map X/Y become world X/-Z. */
final class TerrainMesh {
    static final int N=8, ROW=SIZE*N+3, STRIDE=6;
    static final int CELLS=SIZE*SIZE;
    private static final VertexAttribute[] attributes={
        new VertexAttribute(3,"a_pos"),new VertexAttribute(2,"a_uv"),VertexAttribute.color
    };
    // Per cell: one base + eight possible masks, plus up to 240 detail vertices.
    private final float[] vertices=new float[65535*STRIDE];
    private final short[] indices=new short[CELLS*(9*N*N*6+720)];
    private final Texture[] pages=new Texture[CELLS*9];
    private final int[] starts=new int[pages.length+1];
    private final float[] grid=new float[ROW*ROW];
    private final float[] light=new float[(N+1)*(N+1)];
    private int vc,ic,pageCount,origin,seed;
    private float left,bottom;
    int blades,rocks;
    float minHeight,maxHeight;

    static int hash(int x,int y){
        int n=x*0x9e3779b9+y*0x1f123bb5;
        n=(n^(n>>>16))*0x7feb352d;
        n=(n^(n>>>15))*0x846ca68b;
        return n^(n>>>16);
    }
    static float fraction(int n){return (n>>>8)*0x1p-24f;}
    private float rand(){
        seed^=seed<<13;seed^=seed>>>17;seed^=seed<<5;
        return fraction(seed);
    }
    private static float smooth(float a){return a*a*(3-2*a);}
    private static float noise(float x,float y){
        int i=Mathf.floor(x),j=Mathf.floor(y);
        float u=smooth(x-i),v=smooth(y-j);
        float a=fraction(hash(i,j)),b=fraction(hash(i+1,j));
        float c=fraction(hash(i,j+1)),d=fraction(hash(i+1,j+1));
        return (a+(b-a)*u)*(1-v)+(c+(d-c)*u)*v-.5f;
    }

    // All samples are defined in map coordinates. The asymmetric crest phase
    // continues across tile and mesh boundaries. A few hollows have a raised lip.
    static float relief(Kind kind,int tx,int ty,float u,float v){
        float x=tx+u,y=ty+v;
        float coarse=noise(x*1.13f,y*1.13f);
        float grit=noise(x*3.8f+21,y*3.8f);
        if(kind==Kind.sand || kind==Kind.snow){
            float sweep=noise(x*.48f,y*.64f);
            float phase=5.7f*(x*.48f+y*.83f+sweep*1.02f+coarse*.12f);
            float ridge=Mathf.sin(phase+.42f*Mathf.sin(phase+.92f));
            float h=(.034f+.025f*sweep)*ridge+.009f*Mathf.sin(phase*2.08f+coarse*2.4f)+
                    .069f*sweep+.023f*coarse+.008f*grit;
            int n=hash(tx+138,ty-77);
            if((n&7)<3){
                float dx=(u-.31f-((n>>>4)&255)*(.38f/255))/(.196f+((n>>>12)&15)*.004f);
                float dy=(v-.28f-((n>>>16)&255)*(.44f/255))/(.16f+((n>>>24)&15)*.004f);
                float r=dx*dx+dy*dy;
                if(r<1.4f){
                    float bowl=Math.max(0,1-r*1.55f),rim=Math.max(0,1-Math.abs(r-.72f)*1.65f);
                    h+=.014f*rim-.075f*bowl;
                }
            }
            return Mathf.clamp(h,-.091f,.083f)*(kind==Kind.snow?.52f:1f);
        }
        if(kind==Kind.stone)return .021f*coarse+.023f*grit;
        return .034f*coarse+.014f*grit;
    }

    private void heights(Patch p){
        // One extra row in each direction is used by the central differences.
        for(int j=-1;j<=SIZE*N+1;j++)for(int i=-1;i<=SIZE*N+1;i++){
            int dx=Math.floorDiv(i,N),dy=Math.floorDiv(j,N);
            int k=(dy+1)*BORDER+dx+1;
            int ix=i&(N-1),iy=j&(N-1);
            Kind mat=p.kinds[k];
            float h=0;
            if(mat!=Kind.flat && (ix!=0 || mat==p.kinds[k-1]) &&
               (iy!=0 || mat==p.kinds[k-BORDER]) && (ix!=0 || iy!=0 || mat==p.kinds[k-BORDER-1])){
                h=relief(mat,p.x+dx,p.y+dy,(float)ix/N,(float)iy/N);
            }
            grid[(j+1)*ROW+i+1]=h;
            minHeight=Math.min(minHeight,h);
            maxHeight=Math.max(maxHeight,h);
        }
    }

    private void shade(Kind kind){
        for(int j=0,n=0;j<=N;j++)for(int i=0;i<=N;i++,n++){
            int k=origin+j*ROW+i;
            float dx=(grid[k+1]-grid[k-1])*(N*.5f),dy=(grid[k+ROW]-grid[k-ROW])*(N*.5f);
            float cavity=grid[k]-.25f*(grid[k+1]+grid[k-1]+grid[k+ROW]+grid[k-ROW]);
            float l=1+.49f*dx+.53f*dy-.32f*(dx*dx+dy*dy)+cavity*2.1f;
            if(kind==Kind.sand || kind==Kind.snow)l=Math.min(l,1.135f)-.016f;
            light[n]=Mathf.clamp(l,.61f,1.22f);
        }
    }
    // Interpolate the same diagonal as the renderer, so roots touch the mesh.
    private float height(float u,float v){
        float x=u*N,y=v*N;
        int i=(int)x,j=(int)y,k=origin+j*ROW+i;
        x-=i;y-=j;
        return grid[k]*(1-Math.max(x,y))+grid[k+ROW+1]*Math.min(x,y)+
            (x>=y?grid[k+1]*(x-y):grid[k+ROW]*(y-x));
    }
    private void contact(float u,float v,float radius,float intensity){
        float x=(u+radius*.18f)*N,y=(v+radius*.19f)*N,r=radius*N;
        for(int j=Math.max(1,(int)(y-r));j<=Math.min(N-1,y+r);j++){
            for(int i=Math.max(1,(int)(x-r));i<=Math.min(N-1,x+r);i++){
                float weight=1-((x-i)*(x-i)+(y-j)*(y-j))/(r*r);
                if(weight>0)light[j*(N+1)+i]*=1-intensity*weight*weight;
            }
        }
    }

    private void page(Texture texture){
        if(pageCount>0 && pages[pageCount-1]==texture)return;
        pages[pageCount]=texture;
        starts[pageCount++]=ic;
    }
    private void vertex(float u,float h,float v,float s,float t,float color){
        int k=vc++*STRIDE;
        vertices[k]=left+u;vertices[k+1]=h;vertices[k+2]=-bottom-v;
        vertices[k+3]=s;vertices[k+4]=t;vertices[k+5]=color;
    }
    private void tri(int a,int b,int c){
        indices[ic++]=(short)a;indices[ic++]=(short)b;indices[ic++]=(short)c;
    }
    private void quad(int a,int b,int c,int d){
        tri(a,b,c);tri(a,c,d);
    }
    private static float tint(float light,int mode){
        int c=Mathf.clamp(Math.round(128*light),0,255);
        return Color.toFloatBits(c,c,c,mode);
    }
    private void surface(TextureRegion r,int mode){
        page(r.texture);
        int start=vc;
        for(int j=0,n=0;j<=N;j++)for(int i=0;i<=N;i++,n++){
            float u=(float)i/N,v=(float)j/N;
            vertex(u,grid[origin+j*ROW+i],v,r.u+(r.u2-r.u)*u,r.v2+(r.v-r.v2)*v,tint(light[n],mode));
            if(i<N && j<N){
                int k=start+n;
                quad(k,k+1,k+N+2,k+N+1);
            }
        }
    }

    private static float plant(int rgb,float light,int flex){
        int r=Math.min(255,(int)((rgb>>>16)*light));
        int g=Math.min(255,(int)(((rgb>>>8)&255)*light));
        int b=Math.min(255,(int)((rgb&255)*light));
        return Color.toFloatBits(r,g,b,flex);
    }
    // Each leaf has a fixed root, a broad folded middle and a tapered wind-blown tip.
    private void tuft(float u,float v,Kind kind,float size){
        boolean green=kind==Kind.grass,earth=kind==Kind.dirt || kind==Kind.mud;
        boolean spores=kind==Kind.spores;
        int root=green?0x315c37:earth?0x454025:0x47234f;
        boolean warm=rand()>.61f;
        int middle=green?(warm?0x89b746:0x5ca849):earth?0x81833d:spores?0xac58b6:0x985095;
        int tip=green?(warm?0xd9df70:0x9bdd73):earth?(warm?0xd0bb6a:0xaac460):spores?0xee9be8:0xd67abf;
        float rotation=rand()*Mathf.PI2,shade=.86f+rand()*.23f;
        int count=4+(int)(rand()*4);
        contact(u,v,.158f*size,.30f);
        for(int i=0;i<count;i++){
            float a=rotation+2.4f*i+rand()*.36f;
            float dx=Mathf.cos(a),dy=Mathf.sin(a);
            float frac=(i+.55f)/count;
            float x=u+dx*frac*.041f*size,y=v+dy*frac*.041f*size;
            float h=height(x,y)-.007f;
            float tall=(.175f-.081f*frac)*size*(.84f+.35f*rand());
            float reach=(.013f+.079f*frac)*size;
            float leanX=dx*reach+.022f*size,leanY=dy*reach-.008f*size;
            float w=(.0165f+.010f*rand())*size;
            float wx=dy*w,wy=-dx*w;
            float l=shade*(.96f-.13f*dx+.082f*rand());
            float c0=plant(root,l,128),c1=plant(middle,l,184),c2=plant(tip,l,254);
            int k=vc;
            vertex(x-wx,h,y-wy,0,0,c0);
            vertex(x+wx,h,y+wy,0,0,c0);
            vertex(x+leanX*.31f+wx*.77f,h+tall*.61f,y+leanY*.31f+wy*.77f,0,0,c1);
            vertex(x+leanX*.31f-wx*.77f,h+tall*.61f,y+leanY*.31f-wy*.77f,0,0,c1);
            vertex(x+leanX,h+tall,y+leanY,0,0,c2);
            quad(k,k+1,k+2,k+3);tri(k+3,k+2,k+4);
            blades++;
        }
    }

    // An uneven, partially buried bevel with a slanted cap. Sample the actual
    // floor variant, so a shard follows the palette of its parent rock.
    private final float[] rx=new float[7],ry=new float[7],rz=new float[7];
    private void pebble(float u,float v,float radius,TextureRegion region){
        int corners=radius<.045f?4:5+(int)(rand()*2);
        float angle=rand()*Mathf.PI2;
        float sx=Mathf.cos(angle),sy=Mathf.sin(angle);
        float flat=.57f+rand()*.36f,lift=radius*(.45f+rand()*.46f);
        float base=height(u,v);
        float s=region.u+u*(region.u2-region.u),t=region.v2+v*(region.v-region.v2);
        float albedo=.91f+.36f*rand();
        contact(u,v,radius*1.42f+.058f,.21f+radius*1.05f);
        for(int i=0;i<corners;i++){
            float a=(i+rand()*.27f)*Mathf.PI2/corners;
            float r=radius*(.85f+rand()*.22f);
            float along=Mathf.cos(a)*r,across=Mathf.sin(a)*r*flat;
            rx[i]=along*sx-across*sy;ry[i]=along*sy+across*sx;
            rz[i]=base+lift*(.75f+.17f*Mathf.cos(a)+rand()*.13f);
        }
        int cap=vc;
        for(int i=0;i<corners;i++){
            vertex(u+.63f*rx[i],rz[i],v+.63f*ry[i],s,t,tint(albedo*(1.19f-.11f*sx),64));
            if(i>1)tri(cap,cap+i-1,cap+i);
        }
        for(int i=0;i<corners;i++){
            int j=(i+1)%corners,k=vc;
            float dx=ry[j]-ry[i],dy=rx[i]-rx[j];
            float sun=(-.66f*dx-.74f*dy)/Mathf.sqrt(dx*dx+dy*dy);
            float side=albedo*(.64f+.46f*Math.max(0,sun+.14f));
            float lo=tint(side*.73f,64),hi=tint(side,64);
            float h=base-radius*.52f-.007f;
            vertex(u+rx[i],h,v+ry[i],s,t,lo);
            vertex(u+rx[j],h,v+ry[j],s,t,lo);
            vertex(u+.63f*rx[j],rz[j],v+.63f*ry[j],s,t,hi);
            vertex(u+.63f*rx[i],rz[i],v+.63f*ry[i],s,t,hi);
            quad(k,k+1,k+2,k+3);
        }
        rocks++;
    }

    private final float[] centersX=new float[8],centersY=new float[8],radii=new float[8];
    private int placed;
    private boolean space(float x,float y,float r){
        if(x<r || y<r || x>1-r || y>1-r)return false;
        for(int i=0;i<placed;i++){
            float dx=x-centersX[i],dy=y-centersY[i],distance=r+radii[i];
            if(dx*dx+dy*dy<distance*distance)return false;
        }
        centersX[placed]=x;centersY[placed]=y;radii[placed++]=r;
        return true;
    }
    private void details(Kind kind,TextureRegion region,int x,int y){
        seed=hash(x+6127,y-313)|1;
        placed=0;
        boolean grassy=kind==Kind.grass || kind==Kind.moss || kind==Kind.spores;
        boolean soil=kind==Kind.mud || kind==Kind.dirt;
        if(grassy || soil){
            float coverage=.52f+noise(x*.31f,y*.31f);
            int tufts=grassy?1+(int)(coverage*3.3f+1.8f*rand()):
                (int)(coverage*(kind==Kind.dirt?2.85f:1.18f)+rand());
            for(int i=0;i<tufts;i++){
                float size=(grassy?.71f:.59f)*(.78f+.65f*rand()+coverage*.25f);
                for(int t=0;t<5;t++){
                    float u=.07f+.86f*rand(),v=.07f+.86f*rand();
                    if(space(u,v,.091f*size)){tuft(u,v,kind,size);break;}
                }
            }
        }
        boolean rock=kind==Kind.stone;
        int clusters=rock?1+(int)(rand()*2.4f):soil?(int)(rand()*1.75f):
            kind==Kind.sand?(rand()<.16f?1:0):0;
        for(int i=0;i<clusters && placed<7;i++){
            float radius=rock?.044f+.092f*rand():.025f+.043f*rand();
            float u=.15f+.70f*rand(),v=.15f+.70f*rand();
            if(!space(u,v,radius*1.08f))continue;
            pebble(u,v,radius,region);
            int chips=rock?(int)(1+rand()*3):1;
            for(int j=0;j<chips && placed<7;j++){
                float a=rand()*Mathf.PI2,r=radius*(.21f+rand()*.34f);
                float d=radius*1.12f+r+.073f*rand();
                float cu=u+Mathf.cos(a)*d,cv=v+Mathf.sin(a)*d;
                if(space(cu,cv,r*1.08f))pebble(cu,cv,r,region);
            }
        }
    }

    void build(Dimension.View view,Patch p){
        vc=ic=pageCount=blades=rocks=0;
        minHeight=maxHeight=0;
        heights(p);
        long remaining=p.detailed;
        while(remaining!=0){
            int bit=Long.numberOfTrailingZeros(remaining);
            remaining&=remaining-1;
            int dx=bit%SIZE,dy=bit/SIZE;
            Tile tile=Vars.world.tile(p.x+dx,p.y+dy);
            left=tile.x-.5f;bottom=tile.y-.5f;
            origin=(1+dy*N)*ROW+dx*N+1;
            TextureRegion r=view.region(tile.floor(),tile);
            page(r.texture);
            Kind kind=p.kinds[(dy+1)*BORDER+dx+1];
            shade(kind);
            details(kind,r,tile.x,tile.y);
            surface(r,0);
            int masks=view.groundEdges.collect(tile);
            for(int i=0;i<masks;i++)surface(view.groundEdges.mask(i),32);
        }
        if(p.mesh==null || p.mesh.getMaxVertices()<vc || p.mesh.getMaxIndices()<ic){
            p.release();
            p.mesh=new Mesh(true,vc,ic,attributes);
        }
        p.mesh.setVertices(vertices,0,vc*STRIDE);
        p.mesh.setIndices(indices,0,ic);
        p.nIndices=ic;
        starts[pageCount]=ic;
        if(p.pages==null || p.pages.length<pageCount){
            p.pages=new Texture[pageCount];
            p.starts=new int[pageCount+1];
        }
        p.pageCount=pageCount;
        System.arraycopy(pages,0,p.pages,0,pageCount);
        System.arraycopy(starts,0,p.starts,0,pageCount+1);
    }
}
