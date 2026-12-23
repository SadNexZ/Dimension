package dimension;

import arc.Core;
import arc.Input;
import arc.input.*;
import arc.math.Mathf;
import mindustry.Vars;
import mindustry.gen.Unit;

import static dimension.GraphicsOptions.*;

/** Camera state is independent of the pilot/free input switch. */
final class CameraControls implements InputProcessor {
    final Dimension.View v;
    private final float[] angles={32,0,0,32}, pitches={49,9,56,23}, distances={23,0,29,9};
    private Input input;
    int mode=ORBIT;
    boolean wheeled;
    private boolean settingsHeld,settingsTap;
    private boolean firstVisit=true;
    float visYaw,visTilt,visDist,visX,visY,visZ;
    boolean smoothed;
    CameraControls(Dimension.View view){v=view;}
    float renderYaw(){return smoothed?visYaw:v.yaw;}
    float renderTilt(){return smoothed?visTilt:v.tilt;}
    float renderDistance(){return smoothed?visDist:v.distance;}
    float renderX(){return smoothed?visX:v.cx;}
    float renderY(){return smoothed?visY:v.cy;}
    float renderZ(){return smoothed?visZ:v.cz;}
    void snap(){
        visYaw=v.yaw;visTilt=v.tilt;visDist=v.distance;
        visX=v.cx;visY=v.cy;visZ=v.cz;
        smoothed=true;
    }
    static float angleStep(float from,float to,float k){
        float d=((to-from)%360f+540f)%360f-180f;
        return Math.abs(d)<1e-3f?to:(from+d*k)%360f;
    }
    static float damp(float from,float to,float k){
        return Math.abs(to-from)<1e-4f?to:from+(to-from)*k;
    }
    void smooth(float dt){
        if(!GraphicsOptions.smooth() || !smoothed || dt<=0){snap();return;}
        float kRot=1f-(float)Math.exp(-16f*dt);
        float kZoom=1f-(float)Math.exp(-12f*dt);
        float kPos=1f-(float)Math.exp(-18f*dt);
        visYaw=angleStep(visYaw,v.yaw,kRot);
        visTilt=mode==ALL?angleStep(visTilt,v.tilt,kRot):damp(visTilt,v.tilt,kRot);
        visDist=damp(visDist,v.distance,kZoom);
        visX=damp(visX,v.cx,kPos);
        visY=damp(visY,v.cy,kPos);
        visZ=damp(visZ,v.cz,kPos);
    }
    void attach(){
        detach();
        input=Core.input;
        // F6 and MMB+scroll must be intercepted before Arc records a key or axis.
        input.getInputMultiplexer().addProcessor(0,this);
    }
    void detach(){
        if(input!=null)input.removeProcessor(this);
        input=null;
        settingsHeld=settingsTap=false;
    }
    @Override public boolean keyDown(KeyCode key){
        if(key!=KeyCode.f6 || v.closed)return false;
        if(settingsHeld)return true;
        if(!GraphicsOptions.showing() && ((Core.scene!=null && (Core.scene.hasKeyboard() ||
            Core.scene.hasDialog())) || hudBusy()))return false;
        settingsHeld=settingsTap=true;
        return true;
    }
    @Override public boolean keyUp(KeyCode key){
        if(key!=KeyCode.f6 || !settingsHeld)return false;
        settingsHeld=false;
        return true;
    }
    static boolean hudBusy(){
        return Vars.ui!=null && (Vars.ui.chatfrag!=null && Vars.ui.chatfrag.shown() ||
            Vars.ui.consolefrag!=null && Vars.ui.consolefrag.shown() ||
            Vars.ui.minimapfrag!=null && Vars.ui.minimapfrag.shown());
    }
    boolean toggleSettings(){
        if(!settingsTap)return false;
        settingsTap=false;
        if(GraphicsOptions.showing()){
            Core.scene.getDialog().hide();
        }else if(!Core.scene.hasDialog() && !Core.scene.hasKeyboard() && !hudBusy()){
            v.stop();v.cancelOrbit();
            GraphicsOptions.open();
        }
        return true;
    }
    void switchTo(int next){
        next=Mathf.clamp(next,ORBIT,ALL);
        if(mode==next)return;
        angles[mode]=v.yaw;pitches[mode]=v.tilt;distances[mode]=v.distance;
        boolean wasStrategy=mode==RTS;
        mode=next;
        v.cancelOrbit();
        v.yaw=angles[next];v.tilt=pitches[next];v.distance=distances[next];
        if(next==RTS)v.free=true;
        else if(next==FIRST || wasStrategy)v.free=false;
        if(next==FIRST && firstVisit){
            if(Vars.player!=null && !Vars.player.dead())v.yaw=Vars.player.unit().rotation-90;
            firstVisit=false;
        }
        if(!v.free && Vars.player!=null && !Vars.player.dead())v.follow(Vars.player.unit());
    }
    boolean cycleTapped(){
        return Core.input.keyTap(KeyCode.f10) && !Core.input.ctrl();
    }
    void cycle(){
        int next=(mode+1)%4;
        v.stop();
        switchTo(next);
        Core.settings.put(MODE,next);
        Vars.ui.showInfoToast("F10   ·   "+name(mode),1.6f);
    }
    @Override public boolean scrolled(float amountX,float amountY){
        if(v.closed || amountY==0 || !Float.isFinite(amountY) || !Core.input.keyDown(KeyCode.mouseMiddle))
            return false;
        if(Core.scene!=null && (Core.scene.hasDialog() || Core.scene.hasKeyboard() ||
            (!v.tracking && Core.scene.hasMouse())))return false;
        if(hudBusy())return false;
        wheeled=true;
        zoom(Mathf.clamp(amountY,-12,12)*.135f);
        return true;
    }
    void zoom(float logStep){
        if(logStep==0)return;
        float factor=(float)Math.exp(logStep);
        float offset=mode==FIRST || mode==ALL?3.5f:0;
        float min=mode==FIRST?0:mode==ALL?.5f:6;
        v.distance=Mathf.clamp((v.distance+offset)*factor-offset,min,mode==FIRST?28:52);
    }
    void rotate(float dx,float dy){
        float sensitivity=GraphicsOptions.turn();
        if(mode==FIRST){dx=-dx;dy=-dy;}
        turn(dx*.32f*sensitivity,dy*.24f*sensitivity);
    }
    void turn(float pan,float pitch){
        v.yaw=(v.yaw+pan)%360f;
        v.tilt=switch(mode){
            case FIRST -> Mathf.clamp(v.tilt+pitch,-90,90);
            case ALL -> (v.tilt+pitch)%360f;
            case RTS -> Mathf.clamp(v.tilt+pitch,38,86);
            default -> Mathf.clamp(v.tilt+pitch,Dimension.View.minTilt,Dimension.View.maxTilt);
        };
    }
    boolean eyeView(){
        return mode==FIRST || mode==ALL;
    }
    boolean hidePlayer(Unit u){
        if(!eyeView())return false;
        float r=Math.max(.55f,u.hitSize/Vars.tilesize*.73f);
        return renderDistance()<=r || v.cam.position.dst2(renderX(),renderY(),renderZ())<=r*r;
    }
    float side(int mouse,int total){
        if(mouse<0 || mouse>=total)return 0;
        if(mouse<9)return -(9-mouse)/9f;
        if(mouse>=total-9)return (mouse-total+10)/9f;
        return 0;
    }
    void edges(float dt){
        if(!v.tracking || !v.dragging || !eyeView())return;
        // Continuous turning at a screen edge also works without cursor capture.
        float mx=side(Core.input.mouseX(),Core.graphics.getWidth());
        float my=side(Core.input.mouseY(),Core.graphics.getHeight());
        rotate(mx*dt*280,my*dt*280);
    }
    void pan(float dt){
        v.cy=eyeView()?1.5f:0;
        float side=v.axis(KeyCode.d,KeyCode.a),front=v.axis(KeyCode.w,KeyCode.s);
        if(mode==RTS && edge() && !v.tracking && !Core.scene.hasMouse() &&
           !Core.input.keyDown(KeyCode.mouseLeft) && !Core.input.keyDown(KeyCode.mouseRight)){
            if(side==0)side=side(Core.input.mouseX(),Core.graphics.getWidth());
            if(front==0)front=side(Core.input.mouseY(),Core.graphics.getHeight());
        }
        float rate=Math.max(8,v.distance)*dt*.68f;
        float c=Mathf.cosDeg(v.yaw),s=Mathf.sinDeg(v.yaw);
        if(mode==ALL && Mathf.cosDeg(v.tilt)<0)front=-front;
        v.cx+=rate*(side*c-front*s);
        v.cz-=rate*(side*s+front*c);
        v.cx=Mathf.clamp(v.cx,0,Vars.world.width()-1);
        v.cz=Mathf.clamp(v.cz,1-Vars.world.height(),0);
        if(Core.input.keyTap(KeyCode.home) && !Vars.player.dead()){
            v.cx=Vars.player.unit().x/Vars.tilesize;v.cz=-Vars.player.unit().y/Vars.tilesize;
        }
        Core.camera.position.set(v.cx*Vars.tilesize,-v.cz*Vars.tilesize);
    }

    void position(int w,int h){
        var cam=v.cam;
        float yaw=renderYaw(),tilt=renderTilt(),distance=renderDistance();
        float cx=renderX(),cy=renderY(),cz=renderZ();
        cam.perspective=mode!=RTS;
        cam.fov=eyeView()?GraphicsOptions.fov():42;
        float dist=mode==RTS?14+distance:distance;
        cam.near=eyeView()?Math.max(.032f,Math.min(.32f,dist*.023f)):Math.max(.1f,dist*.06f);
        cam.far=240;
        float sn=Mathf.sinDeg(yaw),cs=Mathf.cosDeg(yaw);
        float rise=Mathf.sinDeg(tilt),run=Mathf.cosDeg(tilt);
        if(mode==ORBIT){
            float d=dist*run;
            cam.position.set(cx+d*sn,cy+dist*rise,cz+d*cs);
            cam.up.set(0,1,0);
            cam.lookAt(cx,cy,cz);
            cam.normalizeUp();
            cam.resize(w,h);
            cam.update();
            return;
        }
        float y=mode==RTS?0:cy;
        if(mode==FIRST && !v.free){
            Unit unit=Vars.player==null || Vars.player.dead()?null:Vars.player.unit();
            float extra=unit==null?.25f:Mathf.clamp(unit.hitSize/Vars.tilesize*.18f,.18f,1.05f);
            y=Math.max(.46f,y+extra);
        }
        // Define both axes explicitly. lookAt with world-up is singular at the poles.
        cam.direction.set(-sn*run,-rise,-cs*run).nor();
        cam.up.set(-sn*rise,run,-cs*rise).nor();
        cam.position.set(cx+dist*sn*run,Math.max(.21f,y+dist*rise),cz+dist*cs*run);
        if(mode==RTS){
            float size=distance*.83f;
            cam.resize(size*w/Math.max(1,h),size);
        }else cam.resize(w,h);
        cam.update();
    }
}
