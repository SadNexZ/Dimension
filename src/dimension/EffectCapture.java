package dimension;

import arc.Core;
import arc.func.*;
import arc.graphics.Texture;
import arc.graphics.g2d.*;
import arc.graphics.gl.Shader;
import arc.math.geom.QuadTree;
import arc.struct.Seq;
import mindustry.entities.EntityGroup;
import mindustry.gen.*;
import java.util.Comparator;
import java.util.Iterator;


// Tap the stock desktop renderer between drawOver and the native entity pass.
//An  EffectState is deliberately never drawn twice. Some renderers shorten trails,
// adjust their own lifetimes, or enqueue lights while drawing.

final class EffectCapture extends EntityGroup<Drawc> {
    final WorldEffects effects;
    private EntityGroup<Drawc> source;
    private Tap tap;
    private Cons<Drawc> nativeDraw;
    private final Cons<Drawc> observe=this::observe;

    EffectCapture(WorldEffects effects){
        super(Drawc.class,false,false);
        this.effects=effects;
    }
    void install(){
        restore();
        effects.reset();
        if(Groups.draw==null || Groups.draw.getClass()!=EntityGroup.class ||
           !(Core.batch instanceof SpriteBatch))return;
        if(tap==null)tap=new Tap();
        source=Groups.draw;
        Groups.draw=this;
    }
    void restore(){
        if(Groups.draw==this)Groups.draw=source;
    }
    void dispose(){
        restore();
        if(tap!=null)tap.dispose();
        tap=null;
        source=null;
    }
    @Override public void draw(Cons<Drawc> draw){
        // Restore the reference BEFORE visiting any entity, even during its draw callback.
        restore();
        nativeDraw=draw;
        try{
            source.draw(observe);
            effects.captured=true;
        }finally{
            nativeDraw=null;
        }
    }
    private void observe(Drawc entity){
        if(!effects.accept(entity)){
            nativeDraw.get(entity);
            return;
        }
        tap.begin();
        try{nativeDraw.get(entity);}
        finally{
            tap.end();
            effects.endEntity();
        }
    }
    // Arc creates exactly the same four vertices for a TextureRegion as it does for Draw.vert.
    final class Tap extends SpriteBatch {
        private Batch previous;
        private final float[] rect=new float[24];

        Tap(){super(8);}
        void begin(){
            previous=Core.batch;
            projectionMatrix.set(Draw.proj());
            transformMatrix.set(Draw.trans());
            colorPacked=Draw.getColorPacked();
            mixColorPacked=Draw.getMixColorPacked();
            blending=Draw.getBlend();
            z=Draw.z();
            Core.batch=this;
        }
        void resume(){
            Core.batch=previous;
            Draw.z(Draw.z());
            Draw.blend(blending);
        }
        void end(){
            resume();
            Draw.color(colorPacked);
            Draw.mixcol(mixColorPacked);
            previous=null;
        }
        @Override protected void draw(TextureRegion region,float x,float y,float ox,float oy,float w,float h,float rotation){
            constructVertices(rect,0,region,x,y,ox,oy,w,h,rotation);
            forward(region.texture,rect,0,24,true);
        }
        @Override protected void draw(Texture texture,float[] data,int offset,int count){
            forward(texture,data,offset,count,false);
        }
        private void forward(Texture texture,float[] data,int offset,int count,boolean sprite){
            // Preserve the sorted baseline batch and its order. Only geometry is mirrored.
            resume();
            try{
                Draw.vert(texture,data,offset,count);
                effects.copy(texture,blending,z,data,offset,count,sprite);
            }finally{Core.batch=this;}
        }
        @Override protected void draw(Runnable callback){
            resume();
            try{Draw.draw(Draw.z(),callback);}finally{Core.batch=this;}
        }
        @Override protected void flush(){
            if(previous==null)return;
            resume();
            try{Draw.flush();}finally{Core.batch=this;}
        }
        @Override protected void setShader(Shader shader,boolean apply){
            if(previous==null){super.setShader(shader,apply);return;}
            resume();
            try{Draw.shader(shader,apply);}finally{Core.batch=this;}
        }
        @Override protected Shader getShader(){
            if(previous==null)return super.getShader();
            resume();
            try{return Draw.getShader();}finally{Core.batch=this;}
        }
    }

    // Blocks and other drawOver listeners may still query the draw list, add effects,
    // or remove an entity in this short interval. All operations use the original list.
    @Override public void add(Drawc a){source.add(a);}
    @Override public int addIndex(Drawc a){return source.addIndex(a);}
    @Override public void remove(Drawc a){source.remove(a);}
    @Override public void removeIndex(Drawc a,int i){source.removeIndex(a,i);}
    @Override public void removeByID(int i){source.removeByID(i);}
    @Override public void clear(){source.clear();}
    @Override public boolean isEmpty(){return source.isEmpty();}
    @Override public Drawc first(){return source.first();}
    @Override public Drawc index(int i){return source.index(i);}
    @Override public int size(){return source.size();}
    @Override public Drawc getByID(int i){return source.getByID(i);}
    @Override public Iterator<Drawc> iterator(){return source.iterator();}
    @Override public Seq<Drawc> rawSeq(){return source.rawSeq();}
    @Override public Seq<Drawc> copy(){return source.copy();}
    @Override public Seq<Drawc> copy(Seq<Drawc> out){return source.copy(out);}
    @Override public Seq<Drawc> checkIDCollisions(){return source.checkIDCollisions();}
    @Override public void each(Cons<Drawc> fn){source.each(fn);}
    @Override public void each(Boolf<Drawc> pred,Cons<Drawc> fn){source.each(pred,fn);}
    @Override public Drawc find(Boolf<Drawc> pred){return source.find(pred);}
    @Override public boolean contains(Boolf<Drawc> pred){return source.contains(pred);}
    @Override public int count(Boolf<Drawc> pred){return source.count(pred);}
    @Override public void sort(Comparator<? super Drawc> c){source.sort(c);}
    @Override public boolean useTree(){return source.useTree();}
    @Override public boolean mappingEnabled(){return source.mappingEnabled();}
    @Override public QuadTree tree(){return source.tree();}
    @Override public Seq<Drawc> intersect(float x,float y,float w,float h){return source.intersect(x,y,w,h);}
    @Override public void intersect(float x,float y,float w,float h,Cons<? super Drawc> c){source.intersect(x,y,w,h,c);}
    @Override public boolean intersect(float x,float y,float w,float h,Boolf<? super Drawc> b){return source.intersect(x,y,w,h,b);}
    @Override public void resize(float x,float y,float w,float h){source.resize(x,y,w,h);}
    @Override public void update(){source.update();}
    @Override public void update(Boolf<Drawc> b){source.update(b);}
    @Override public void fixedUpdate(int n){source.fixedUpdate(n);}
    @Override public void fixedUpdate(int a,int b){source.fixedUpdate(a,b);}
    @Override public void collide(){source.collide();}
    @Override public void updatePhysics(){source.updatePhysics();}
}
