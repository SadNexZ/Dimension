package dimension;

import arc.graphics.*;
import arc.math.geom.*;
import arc.util.serialization.Jval;
import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

// GBL parser BTW
final class Glb {
    static void require(boolean ok,String why){if(!ok)throw new IllegalArgumentException(why);}
    static float[] vector(Jval v,float... defaults){
        if(v==null)return defaults;
        require(v.asArray().size==defaults.length,"vector length");
        for(int i=0;i<defaults.length;i++){
            defaults[i]=v.asArray().get(i).asFloat();
            require(Float.isFinite(defaults[i]),"nonfinite value");
        }
        return defaults;
    }
    static final class Part {
        Mesh mesh;
        Texture texture;
        float[] rgba, batchVertices;
        String name;
        int count;
    }
    static final class Node {
        String name;
        int parent;
        Part[] parts;
        final Mat3D local=new Mat3D(),world=new Mat3D();
        boolean uniform;
    }
    static boolean isUniform(Mat3D mat){
        float[] m=mat.val;
        float l0=m[0]*m[0]+m[1]*m[1]+m[2]*m[2];
        float l1=m[4]*m[4]+m[5]*m[5]+m[6]*m[6];
        float l2=m[8]*m[8]+m[9]*m[9]+m[10]*m[10];
        float d01=m[0]*m[4]+m[1]*m[5]+m[2]*m[6];
        float d02=m[0]*m[8]+m[1]*m[9]+m[2]*m[10];
        float d12=m[4]*m[8]+m[5]*m[9]+m[6]*m[10];
        float tol=l0*1e-3f;
        return l0>1e-10f && Math.abs(l1-l0)<=tol && Math.abs(l2-l0)<=tol &&
            Math.abs(d01)<=tol && Math.abs(d02)<=tol && Math.abs(d12)<=tol;
    }
    final ArrayList<Node> nodes=new ArrayList<>();
    final ArrayList<Part> parts=new ArrayList<>();
    final Map<Integer,Texture> images=new HashMap<>();
    final Map<Integer,Part[]> meshes=new HashMap<>();
    final HashSet<Integer> visited=new HashSet<>();
    float maxY=-Float.MAX_VALUE;
    float minX=Float.MAX_VALUE,minY=Float.MAX_VALUE,minZ=Float.MAX_VALUE;
    float maxX=-Float.MAX_VALUE,maxZ=-Float.MAX_VALUE,span;
    int vertices;
    private Jval json;
    private ByteBuffer bin;
    private final Map<Part,float[]> positions=new HashMap<>();
    private final boolean batched;
    Glb(byte[] data){this(data,false);}
    Glb(byte[] data,boolean batched){
        this.batched=batched;
        try{
            require(data.length>=28 && data.length<=33554432,"GLB size");
            ByteBuffer b=ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);
            require(b.getInt()==0x46546c67 && b.getInt()==2 && b.getInt()==data.length,"GLB header");
            int n=b.getInt();
            require(n>0 && n<=4194304 && n<=b.remaining()-12 && b.getInt()==0x4e4f534a,"JSON chunk");
            json=Jval.read(new String(data,20,n,StandardCharsets.UTF_8));
            require("2.0".equals(json.get("asset").getString("version")),"glTF 2.0 required");
            require(!json.has("extensionsRequired") || json.get("extensionsRequired").asArray().size==0,"required extension");
            b.position(20+n);
            int size=b.getInt();
            require(b.getInt()==0x004e4942 && size==b.remaining(),"BIN chunk");
            bin=b.slice().order(ByteOrder.LITTLE_ENDIAN);
            Jval buf=item("buffers",0);
            require(!buf.has("uri") && buf.getInt("byteLength",-1)>0 && buf.getInt("byteLength",-1)<=size,"embedded buffer");
            Jval scene=item("scenes",json.getInt("scene",0));
            for(Jval root:scene.get("nodes").asArray())node(root.asInt(),-1,0);
            span=Math.max(maxX-minX,maxZ-minZ);
            require(Float.isFinite(span) && span>.00001f,"empty geometry");
        }catch(RuntimeException e){dispose();throw e;}
        finally{json=null;bin=null;positions.clear();}
    }
    Jval item(String key,int i){
        require(i>=0 && json.has(key) && i<json.get(key).asArray().size,"invalid "+key+" index");
        return json.get(key).asArray().get(i);
    }
    Jval view(int id){
        Jval v=item("bufferViews",id);
        int at=v.getInt("byteOffset",0),len=v.getInt("byteLength",-1);
        require(v.getInt("buffer",-1)==0 && at>=0 && len>0 && (long)at+len<=bin.limit(),"buffer range");
        return v;
    }
    class Access {
        int base,stride,count,kind;
        Access(int id,String type,int width){
            Jval a=item("accessors",id);
            require(type.equals(a.getString("type")) && !a.has("sparse"),"unsupported accessor");
            kind=a.getInt("componentType",0);
            require(width==1 ? kind==5121 || kind==5123 || kind==5125 : kind==5126,"component type");
            int bytes=width*(kind==5121?1:kind==5123?2:4);
            Jval v=view(a.getInt("bufferView",-1));
            int offset=a.getInt("byteOffset",0);
            count=a.getInt("count",0);
            stride=v.getInt("byteStride",bytes);
            require(count>0 && count<=300000 && stride>=bytes && offset>=0 &&
                offset+(long)(count-1)*stride+bytes<=v.getInt("byteLength",0),"accessor range");
            base=v.getInt("byteOffset",0)+offset;
        }
        int index(int i){
            int p=base+stride*i;
            return kind==5121?bin.get(p)&255:kind==5123?bin.getShort(p)&65535:bin.getInt(p);
        }
        float f(int i,int k){
            float v=bin.getFloat(base+stride*i+k*4);
            require(Float.isFinite(v),"nonfinite vertex");
            return v;
        }
    }
    Texture png(int id){
        if(images.containsKey(id))return images.get(id);
        Jval image=item("images",id);
        require("image/png".equals(image.getString("mimeType")) && images.size()<16,"embedded PNG required");
        Jval v=view(image.getInt("bufferView",-1));
        int start=v.getInt("byteOffset",0),len=v.getInt("byteLength",0);
        ByteBuffer header=bin.duplicate().order(ByteOrder.BIG_ENDIAN);
        require(len>=24 && header.getLong(start)==0x89504e470d0a1a0aL,"PNG header");
        int w=header.getInt(start+16),h=header.getInt(start+20);
        require(w>0 && h>0 && w<=2048 && h<=2048,"PNG dimensions");
        Pixmap pm=new Pixmap(bin.array(),bin.arrayOffset()+start,len);
        try{
            Texture tex=new Texture(pm);
            images.put(id,tex);
            return tex;
        }finally{pm.dispose();}
    }
    Part part(Jval p){
        require(p.getInt("mode",4)==4 && !p.has("targets"),"triangles only");
        Jval a=p.get("attributes");
        Access pos=new Access(a.getInt("POSITION",-1),"VEC3",3);
        Access uv=a.has("TEXCOORD_0")?new Access(a.getInt("TEXCOORD_0",-1),"VEC2",2):null;
        Access ix=p.has("indices")?new Access(p.getInt("indices",-1),"SCALAR",1):null;
        Part part=new Part();parts.add(part);
        part.count=ix==null?pos.count:ix.count;
        vertices+=part.count;
        require(vertices<=300000 && part.count%3==0 && (uv==null || uv.count==pos.count),"triangle count or UV mismatch");
        Jval mat=p.has("material")?item("materials",p.getInt("material",-1)):Jval.newObject();
        require("OPAQUE".equals(mat.getString("alphaMode","OPAQUE")),"opaque material required");
        part.name=mat.getString("name","");
        Jval paint=mat.get("pbrMetallicRoughness");
        if(paint==null)paint=Jval.newObject();
        part.rgba=vector(paint.get("baseColorFactor"),1,1,1,1);
        for(int i=0;i<3;i++)part.rgba[i]=(float)Math.pow(Math.max(0,part.rgba[i]),1/2.2);
        require(!batched || !paint.has("baseColorTexture"),"batched geometry expects flat colors");
        if(paint.has("baseColorTexture")){
            Jval t=paint.get("baseColorTexture");
            require(uv!=null && t.getInt("texCoord",0)==0,"UV0 required");
            part.texture=png(item("textures",t.getInt("index",-1)).getInt("source",-1));
        }
        float[] data=new float[part.count*8];
        Vec3 left=new Vec3(),right=new Vec3();
        for(int i=0;i<part.count;i++){
            int k=ix==null?i:ix.index(i),o=i*8;
            require(k>=0 && k<pos.count,"vertex index");
            for(int j=0;j<3;j++)data[o+j]=pos.f(k,j);
            if(uv!=null){data[o+3]=uv.f(k,0);data[o+4]=uv.f(k,1);}
            if(i%3==2){
                int f=o-16;
                left.set(data[f+8]-data[f],data[f+9]-data[f+1],data[f+10]-data[f+2]);
                right.set(data[o]-data[f],data[o+1]-data[f+1],data[o+2]-data[f+2]);
                left.crs(right).nor();
                for(int j=f;j<=o;j+=8){data[j+5]=left.x;data[j+6]=left.y;data[j+7]=left.z;}
            }
        }
        positions.put(part,data);
        // Cargo and ore use a shared vertex layout; no separate GPU mesh per swatch.
        if(batched){
            part.batchVertices=data;
            return part;
        }
        part.mesh=new Mesh(true,part.count,0,new VertexAttribute(3,"a_pos"),new VertexAttribute(2,"a_uv"),new VertexAttribute(3,"a_normal"));
        part.mesh.setVertices(data);
        return part;
    }
    Part[] mesh(int id){
        if(meshes.containsKey(id))return meshes.get(id);
        var primitives=item("meshes",id).get("primitives").asArray();
        require(primitives.size>0 && primitives.size<=128,"primitive count");
        Part[] result=new Part[primitives.size];
        for(int i=0;i<result.length;i++)result[i]=part(primitives.get(i));
        meshes.put(id,result);
        return result;
    }
    void node(int id,int parent,int depth){
        require(depth<64 && visited.add(id) && nodes.size()<512,"invalid node tree");
        Jval j=item("nodes",id);
        require(!j.has("skin"),"rigid parts only");
        Node n=new Node();
        n.name=j.getString("name","");n.parent=parent;
        if(j.has("matrix"))n.local.set(vector(j.get("matrix"),new float[16]));
        else{
            float[] t=vector(j.get("translation"),0,0,0),q=vector(j.get("rotation"),0,0,0,1),s=vector(j.get("scale"),1,1,1);
            n.local.set(new Vec3(t[0],t[1],t[2]),new Quat(q[0],q[1],q[2],q[3]),new Vec3(s[0],s[1],s[2]));
        }
        if(parent>=0)n.world.set(nodes.get(parent).world);
        n.world.mul(n.local);
        n.uniform=isUniform(n.world);
        int index=nodes.size();nodes.add(n);
        if(j.has("mesh")){
            n.parts=mesh(j.getInt("mesh",-1));
            float[] m=n.world.val;
            for(Part p:n.parts){
                float[] d=positions.get(p);
                for(int k=0;k<d.length;k+=8){
                    float x=m[0]*d[k]+m[4]*d[k+1]+m[8]*d[k+2]+m[12];
                    float y=m[1]*d[k]+m[5]*d[k+1]+m[9]*d[k+2]+m[13];
                    float z=m[2]*d[k]+m[6]*d[k+1]+m[10]*d[k+2]+m[14];
                    minX=Math.min(minX,x);maxX=Math.max(maxX,x);minY=Math.min(minY,y);maxY=Math.max(maxY,y);
                    minZ=Math.min(minZ,z);maxZ=Math.max(maxZ,z);
                }
            }
        }
        if(j.has("children"))for(Jval child:j.get("children").asArray())node(child.asInt(),index,depth+1);
    }
    void dispose(){
        for(Part p:parts)if(p.mesh!=null)p.mesh.dispose();
        for(Texture t:images.values())t.dispose();
        parts.clear();images.clear();nodes.clear();meshes.clear();
    }
}
