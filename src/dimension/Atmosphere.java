package dimension;

import arc.graphics.*;
import arc.graphics.g3d.Camera3D;
import arc.graphics.gl.Shader;
import arc.math.Mathf;
import arc.util.Log;
import mindustry.Vars;
import mindustry.content.Planets;

/** fog future, and little bit cosmos. */
final class Atmosphere {
    static final String VERT="varying highp vec2 v_site;\n";
    static final String LIGHT="""
        uniform vec4 u_eyePos;
        uniform float u_planet;
        uniform float u_sunScale;
        vec3 sceneLight(vec3 n, vec3 pos, float groundAo){
            vec3 L = normalize(vec3(-0.38, 0.90, 0.42));
            vec3 back = normalize(vec3(0.42, 0.30, -0.52));
            vec3 skyTop = mix(vec3(0.49, 0.52, 0.57), vec3(0.56, 0.49, 0.46), u_planet);
            vec3 skyLow = mix(vec3(0.36, 0.38, 0.43), vec3(0.40, 0.34, 0.31), u_planet);
            vec3 sunCol = mix(vec3(0.51, 0.50, 0.47), vec3(0.56, 0.50, 0.43), u_planet);
            float ambientScale = mix(1.0, 0.62, 1.0 - u_sunScale);
            vec3 hemi = mix(skyLow, skyTop, n.y * 0.5 + 0.5) * ambientScale;
            float diff = max(0.0, dot(n, L));
            float rim = max(0.0, dot(n, back)) * 0.06 * ambientScale;
            vec3 V = normalize(mix(u_eyePos.xyz, u_eyePos.xyz - pos, u_eyePos.w));
            vec3 H = normalize(L + V);
            float s = max(0.0, dot(n, H));
            s *= s; s *= s; s *= s; s *= s;
            float spec = s * 0.11 * min(1.0, diff * 8.0) * u_sunScale;
            float ao = mix(1.0, 0.82 + 0.18 * smoothstep(0.0, 0.42, max(0.0, pos.y)), groundAo);
            return (hemi + sunCol * diff * u_sunScale + skyTop * rim + sunCol * spec) * ao;
        }
        """;
    static final String SKY="""
        uniform highp vec4 u_horizon;
        uniform vec3 u_mist;
        uniform float u_skyDark;
        vec3 skyColor(){
            highp float h=u_horizon.z+gl_FragCoord.y*u_horizon.w;
            vec3 low=mix(vec3(0.394,0.455,0.548),u_mist,smoothstep(-0.60,0.0,h));
            vec3 middle=vec3(0.243,0.336,0.474);
            vec3 zenith=vec3(0.071,0.115,0.207);
            return mix(mix(low,middle,smoothstep(0.0,0.32,h)),zenith,smoothstep(0.13,1.06,h))*mix(1.0,0.22,u_skyDark);
        }
        """;
    static final String FRAG=VERT+SKY+"""
        uniform highp vec4 u_haze;
        uniform vec4 u_darkness;
        uniform sampler2D u_lightmap;
        highp float obscured(){
            if(u_haze.w<=0.0)return 0.0;
            highp float d=distance(v_site,u_haze.xy);
            highp vec2 tile=vec2(v_site.x,-v_site.y)+vec2(0.5);
            highp vec2 border=min(tile,u_horizon.xy-tile);
            highp float edge=1.0-smoothstep(0.0,6.0,min(border.x,border.y));
            // Keep the immediate play area clear even at the edge of a small map.
            return max(smoothstep(u_haze.z,u_haze.w,d),edge*smoothstep(3.0,13.0,d));
        }
        vec4 air(vec4 paint){
            if(u_darkness.w>0.001){
                vec2 luv=clamp((v_site-u_darkness.xy)*u_darkness.z+0.5,0.0,1.0);
                vec3 lm=texture2D(u_lightmap,luv).rgb;
                paint.rgb*=mix(vec3(1.0),lm,u_darkness.w);
            }
            if(u_haze.w<=0.0)return paint;
            return vec4(mix(paint.rgb,skyColor(),obscured()),paint.a);
        }
        """;
    private Mesh sky;
    private final CelestialSky cosmos=new CelestialSky();
    final WorldLights lights=new WorldLights();
    private boolean simple;
    private Shader shader,last;
    private float start,end,base,slope;
    private int width,height;
    private boolean enabled,dusty;
    float darkness,eclipse,sunScale=1f,skyDark,lightRadius=64f;
    final Color ambient=new Color();

    private void readRules(){
        var rules=Vars.state!=null?Vars.state.rules:null;
        boolean hasLighting=rules!=null && rules.lighting && rules.ambientLight!=null &&
            rules.ambientLight.a>.0001f && (Vars.renderer==null || Vars.renderer.drawLight);
        darkness=hasLighting?Mathf.clamp(rules.ambientLight.a):0f;
        float solar=rules==null?1f:Mathf.clamp(rules.solarMultiplier,0f,1f);
        eclipse=Mathf.clamp(Math.max(darkness,1f-solar));
        sunScale=1f-eclipse*.95f;
        skyDark=eclipse;
    }
    void prepareLights(SceneCamera cam,int x0,int y0,int x1,int y1){
        readRules();
        if(darkness>.001f){
            ambient.set(Vars.state.rules.ambientLight);
            lightRadius=cam.range;
            lights.build(cam.centerX,cam.centerZ,cam.range,x0,y0,x1,y1,ambient);
        }
    }
    void begin(SceneCamera cam,int pixels,int fog,int skyMode){
        last=null;
        readRules();
        enabled=fog>0;
        dusty=skyMode>0 && Vars.state!=null && Vars.state.rules!=null &&
            Planets.erekir!=null && Vars.state.getPlanet()==Planets.erekir;
        width=Vars.world.width();height=Vars.world.height();
        end=cam.range-1.25f;
        float fraction=fog==1?.76f:fog==2?.56f:.37f;
        start=fraction*end;
        float up=cam.perspective?cam.up.y*(float)Math.tan(cam.fov*Math.PI/360):0;
        base=cam.direction.y-up;
        slope=2*up/Math.max(1,pixels);
        float dim=1f-.78f*skyDark;
        Gl.clearColor(.394f*dim,.455f*dim,.548f*dim,1);
        Gl.clear(Gl.colorBufferBit|Gl.depthBufferBit);
        float top=cam.direction.y+Math.abs(up);
        if(top<=-.6f)return;
        if(sky==null){
            sky=new Mesh(true,3,0,new VertexAttribute(2,"a_clip"));
            sky.setVertices(new float[]{-1,-1,3,-1,-1,3});
        }
        Gl.disable(Gl.depthTest);
        // Looking down or using the orthographic strategy camera needs only the fog backdrop.
        if(cam.perspective && top>0f && skyMode>0 && !simple){
            try{
                cosmos.draw(cam,sky,skyMode,!dusty,eclipse);
                return;
            }catch(RuntimeException error){
                simple=true;
                cosmos.dispose();
                Log.err("Dimension: falling back to the sky gradient.",error);
            }
        }
        if(shader==null)shader=new Shader("attribute vec2 a_clip; void main(){gl_Position=vec4(a_clip,0.,1.);}",
            SKY+"void main(){gl_FragColor=vec4(skyColor(),1.);}");
        shader.bind();
        horizon(shader);
        sky.render(shader,Gl.triangles,0,3);
    }
    void horizon(Shader program){
        program.setUniformf("u_horizon",width,height,base,slope);
        if(program.hasUniform("u_skyDark"))program.setUniformf("u_skyDark",skyDark);
        // Transparent passes which need only the distance fade compile out the colour.
        if(!program.hasUniform("u_mist"))return;
        if(dusty)program.setUniformf("u_mist",.695f,.490f,.433f);
        else program.setUniformf("u_mist",.493f,.568f,.666f);
    }
    static void bind(Camera3D camera,Shader program){
        boolean erekir=camera instanceof SceneCamera sc && sc.active && sc.air.dusty;
        float sun=camera instanceof SceneCamera sc && sc.active?sc.air.sunScale:1f;
        float dark=camera instanceof SceneCamera sc && sc.active?sc.air.skyDark:0f;
        if(program.hasUniform("u_planet"))program.setUniformf("u_planet",erekir?1f:0f);
        if(program.hasUniform("u_sunScale"))program.setUniformf("u_sunScale",sun);
        if(program.hasUniform("u_skyDark"))program.setUniformf("u_skyDark",dark);
        if(program.hasUniform("u_eyePos")){
            if(camera.perspective)program.setUniformf("u_eyePos",camera.position.x,camera.position.y,camera.position.z,1f);
            else program.setUniformf("u_eyePos",-camera.direction.x,-camera.direction.y,-camera.direction.z,0f);
        }
        if(camera instanceof SceneCamera sc && sc.active && sc.air.darkness>.001f && sc.air.lights.texture()!=null){
            if(program.hasUniform("u_lightmap")){
                sc.air.lights.texture().bind(1);
                Gl.activeTexture(Gl.texture0);
                program.setUniformi("u_lightmap",1);
            }
            if(program.hasUniform("u_darkness"))
                program.setUniformf("u_darkness",sc.centerX,sc.centerZ,.5f/Math.max(1f,sc.air.lightRadius),sc.air.darkness);
        }else if(program.hasUniform("u_darkness")){
            program.setUniformf("u_darkness",0f,0f,0f,0f);
        }
        if(camera instanceof SceneCamera c && c.active){
            Atmosphere a=c.air;
            if(a.last==program)return;
            a.last=program;
            if(a.enabled){
                program.setUniformf("u_haze",c.centerX,c.centerZ,a.start,a.end);
                a.horizon(program);
                return;
            }
        }
        if(program.hasUniform("u_haze"))program.setUniformf("u_haze",0f,0f,0f,0f);
    }
    void dispose(){
        lights.dispose();
        cosmos.dispose();
        if(shader!=null)shader.dispose();
        if(sky!=null)sky.dispose();
        sky=null;shader=null;last=null;simple=false;
    }
}
