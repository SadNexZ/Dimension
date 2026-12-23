package dimension;

import arc.files.Fi;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.*;
import java.util.regex.Pattern;
import java.util.zip.Inflater;
import java.util.zip.InflaterInputStream;

/** I think...
 * its just quest for you, anyone who might need to extract models from a .dim file. */
final class ModelPack extends Fi {
    static final String NAME="library.dim";
    static final byte[] HEADER={'D','I','M','3',1};
    static final int IV_BYTES=12,TAG_BITS=128,MAX_PACK=64<<20,MAX_TOTAL=128<<20,MAX_FILES=4096;
    static final Pattern PATH=Pattern.compile("(?:units/)?[A-Za-z0-9_-]+\\.glb|[A-Za-z0-9_-]+\\.json");
    private record Entry(int offset,int length,int size){}
    private final Map<String,Entry> index;
    private final byte[] compressed;
    private final String name;

    private ModelPack(String path,String name,byte[] compressed,Map<String,Entry> index){
        super(path);
        this.name=name;
        this.compressed=compressed;
        this.index=index;
    }
    static Cipher cipher(int mode,byte[] iv)throws GeneralSecurityException{
        Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(mode,new SecretKeySpec(ModelKey.bytes(),"AES"),new GCMParameterSpec(TAG_BITS,iv));
        cipher.updateAAD(HEADER);
        return cipher;
    }
    static int limit(String name){
        return name.endsWith(".json")?4<<20:name.startsWith("units/")?8<<20:32<<20;
    }
    static Fi open(Fi dir){
        if(dir instanceof ModelPack)return dir;
        Fi file=dir.child(NAME);
        if(!file.exists())return dir; // Loose files remain supported for F7 overrides and development.
        try{
            long n=file.length();
            int start=HEADER.length+IV_BYTES;
            if(n<=start+TAG_BITS/8 || n>MAX_PACK)throw new IOException("Invalid pack length");
            byte[] sealed;
            try(InputStream in=file.read()){
                sealed=in.readNBytes((int)n);
                if(sealed.length!=n || in.read()!=-1)throw new IOException("Truncated model pack");
            }
            if(!Arrays.equals(sealed,0,HEADER.length,HEADER,0,HEADER.length))
                throw new IOException("Unknown model pack version");
            byte[] iv=Arrays.copyOfRange(sealed,HEADER.length,start);
            // Authenticate the complete directory and payload before parsing any entry.
            byte[] data=cipher(Cipher.DECRYPT_MODE,iv).doFinal(sealed,start,sealed.length-start);
            DataInputStream input=new DataInputStream(new ByteArrayInputStream(data));
            int count=input.readInt();
            if(count<1 || count>MAX_FILES)throw new IOException("Invalid model count");
            Map<String,Entry> index=new HashMap<>();
            long total=0;
            for(int i=0;i<count;i++){
                String key=input.readUTF();
                int size=input.readInt(),length=input.readInt();
                if(key.length()>256 || !PATH.matcher(key).matches() || size<1 || size>limit(key) ||
                    (total+=size)>MAX_TOTAL || length<1 || length>input.available() || index.containsKey(key))
                    throw new IOException("Invalid model entry");
                index.put(key,new Entry(data.length-input.available(),length,size));
                input.skipNBytes(length);
            }
            if(input.available()!=0 || !index.containsKey("index.json"))throw new IOException("Invalid model index");
            return new ModelPack(file.path(),"",data,index);
        }catch(IOException | GeneralSecurityException ex){
            throw new IllegalArgumentException("Cannot read Dimension model pack "+file.path(),ex);
        }
    }
    @Override public Fi child(String child){
        return new ModelPack(path()+"/"+child,name.isEmpty()?child:name+"/"+child,compressed,index);
    }
    @Override public boolean isDirectory(){return name.isEmpty() || name.equals("units");}
    @Override public boolean exists(){return isDirectory() || index.containsKey(name);}
    @Override public long length(){
        Entry e=index.get(name);
        return e==null?0:e.size;
    }
    @Override public String readString(){return new String(readBytes(),StandardCharsets.UTF_8);}
    @Override public InputStream read(){return new ByteArrayInputStream(readBytes());}
    @Override public byte[] readBytes(){
        Entry e=index.get(name);
        if(e==null)throw new IllegalArgumentException("Unknown packed model "+name);
        Inflater inflater=new Inflater();
        try(var in=new InflaterInputStream(new ByteArrayInputStream(compressed,e.offset,e.length),inflater,8192)){
            byte[] bytes=new byte[e.size];
            if(in.readNBytes(bytes,0,e.size)!=e.size || in.read()!=-1 || !inflater.finished() ||
                inflater.getBytesRead()!=e.length)throw new IOException("Invalid model length");
            return bytes;
        }catch(IOException ex){
            throw new IllegalArgumentException("Invalid packed model "+name,ex);
        }finally{
            inflater.end();
        }
    }
}
