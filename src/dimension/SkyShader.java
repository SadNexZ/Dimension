package dimension;

/** A continuous northern hemisphere. All texture lookups use directions, including at the zenith. */
final class SkyShader {
    static final String BACK_VERTEX="""
        attribute vec2 a_clip;
        uniform highp vec3 u_forward,u_right,u_up;
        varying highp vec3 v_ray;
        void main(){
            v_ray=u_forward+a_clip.x*u_right+a_clip.y*u_up;
            gl_Position=vec4(a_clip,0.0,1.0);
        }
        """;
    private static final String AIR="""
        uniform sampler2D u_field;
        uniform highp vec4 u_sun;
        uniform highp vec3 u_sky;
        uniform highp vec4 u_eclipse;
        varying highp vec3 v_ray;
        vec3 limbColor(){
            return mix(vec3(0.65,0.36,1.0),vec3(1.0,0.42,0.13),u_sky.z);
        }
        // Intersect a high, shallow layer. Two periodic fields drift at different speeds.
        vec3 clouds(vec3 ray,vec3 sky){
            if(u_sky.y<0.5 || ray.y<=0.015)return sky;
            highp vec2 uv=ray.xz/(ray.y+0.075)*vec2(0.143,0.227);
            vec2 field=texture2D(u_field,uv+vec2(u_sky.x,0.0)).rg;
            vec2 detail=texture2D(u_field,uv*2.83+0.071*field+
                vec2(2.0,-1.0)*u_sky.x).rg;
            float density=0.73*field.r+0.31*detail.g+0.12*field.g;
            float cover=smoothstep(0.535,0.82,density);
            float top=smoothstep(0.657,0.695,density);
            float strand=smoothstep(0.63,0.78,field.g+detail.r*0.21);
            float scatter=pow(max(0.0,dot(ray,u_sun.xyz)),6.0);
            float veil=smoothstep(0.015,0.18,ray.y)*(1.0-smoothstep(0.18,0.88,ray.y));
            vec3 shade=mix(vec3(0.69,0.38,0.42),vec3(0.43,0.49,0.69),u_sky.z);
            vec3 tint=mix(shade,vec3(1.0,0.71,0.50),scatter);
            tint+=vec3(0.17,0.18,0.17)*(top+0.54*detail.r);
            tint*=mix(1.0,0.32,u_eclipse.w);
            return mix(sky,tint,(0.31*cover+0.12*top+0.095*strand)*veil);
        }
        """;
    static final String BACK_FRAGMENT=Atmosphere.SKY+AIR+"""
        uniform highp vec4 u_planet,u_moon;
        // Stereographic coordinates avoid a longitude seam or a pinched cap at the pole.
        vec3 space(vec3 dir){
            float h=dir.y;
            highp vec2 uv=dir.xz/(1.0+h);
            vec2 mist=texture2D(u_field,uv*0.95+0.26).rg;
            vec2 knots=texture2D(u_field,uv*3.13+0.067*mist).rg;
            float band=dot(dir,vec3(0.36,0.65,0.67))+0.27*(mist.r-0.5)+0.085*(knots.g-0.5);
            float ribbon=exp2(-26.0*band*band);
            float core=exp2(-176.0*band*band);
            float fleck=mist.g*0.83+knots.r*0.55;
            vec3 color=mix(vec3(0.245,0.384,0.604),vec3(0.072,0.105,0.252),smoothstep(0.05,0.52,h));
            color=mix(color,vec3(0.018,0.016,0.068),smoothstep(0.30,0.94,h));
            float dust=(1.0-u_sky.z)*(1.0-smoothstep(0.11,0.68,h));
            color=mix(color,vec3(0.77,0.335,0.21),0.63*dust);
            color*=mix(1.0,0.28,u_eclipse.w);
            float night=smoothstep(0.06,0.58,h);
            vec3 gas=mix(vec3(0.045,0.135,0.27),vec3(0.218,0.067,0.315),mist.r);
            color+=gas*night*(0.17*mist.r+0.72*ribbon*fleck+0.43*core*knots.g);
            vec4 field=texture2D(u_field,uv*2.94+0.17);
            vec4 fine=texture2D(u_field,mat2(4.21,-1.44,1.44,4.21)*uv);
            vec3 stars=mix(vec3(0.66,0.82,1.0),vec3(1.0,0.84,0.68),field.g);
            float light=1.23*field.b+0.43*fine.b+0.20*field.a+
                (0.095+0.38*ribbon*fleck)*fine.a;
            float starVis=mix(0.105+0.74*night,0.35+0.65*night,u_eclipse.w);
            return color+stars*light*starVis;
        }
        void main(){
            vec3 horizon=skyColor();
            highp vec3 ray=normalize(v_ray);
            if(ray.y<=0.0){
                gl_FragColor=vec4(horizon,1.0);
                return;
            }
            vec3 sky=space(ray);
            float sunDist=max(0.0,distance(ray,u_sun.xyz)/u_sun.w-1.0);
            float sunDim=mix(1.0,0.28,u_eclipse.w);
            float bloom=exp2(-0.45*sunDist);
            sky+=(vec3(0.45,0.19,0.028)*bloom+vec3(0.59,0.22,0.045)*exp2(-3.75*sunDist))*sunDim;
            sky+=vec3(1.0,0.78,0.34)*exp2(-17.0*sunDist)*mix(1.0,0.2,u_eclipse.w);
            vec3 edge=ray-u_planet.xyz;
            float halo=max(0.0,length(edge)/u_planet.w-1.0);
            float sunward=clamp(0.46+dot(edge,u_sun.xyz)/u_planet.w,0.0,1.0);
            sky+=limbColor()*(0.08+0.92*sunward)*(0.47*exp2(-9.0*halo)+0.83*exp2(-56.0*halo));
            sky+=vec3(1.0,0.62,0.24)*u_eclipse.w*(0.48*exp2(-4.5*halo)+0.92*exp2(-22.0*halo));
            sky+=vec3(0.21,0.29,0.43)*exp2(-17.0*max(0.0,distance(ray,u_moon.xyz)/u_moon.w-1.0));
            sky=mix(horizon,sky,smoothstep(0.0,0.215,ray.y));
            gl_FragColor=vec4(clouds(ray,sky),1.0);
        }
        """;
    static final String BODY_VERTEX="""
        attribute vec4 a_body,a_ink;
        attribute vec3 a_point;
        uniform mat4 u_view;
        uniform highp vec3 u_sky;
        uniform highp vec4 u_eclipse;
        varying highp vec3 v_ray;
        varying vec3 v_normal;
        varying vec4 v_ink;
        void main(){
            highp vec3 p=a_point;
            if(a_ink.w<2.5){
                float rate=a_ink.w<0.5?3.0:(a_ink.w<1.5?2.0:1.0);
                float angle=u_sky.x*6.2831853*rate;
                float c=cos(angle),s=sin(angle);
                p.xz=mat2(c,s,-s,c)*p.xz;
            }
            v_normal=p;
            v_ink=a_ink;
            bool isPlanet=a_ink.w>=0.5 && a_ink.w<1.5;
            highp vec3 axis=isPlanet?u_eclipse.xyz:a_body.xyz;
            v_ray=axis+p*a_body.w;
            float dist=a_ink.w<0.5?95.0:(isPlanet?80.0:90.0);
            gl_Position=u_view*vec4(v_ray*dist,1.0);
        }
        """;
    static final String BODY_FRAGMENT=AIR+"""
        varying vec3 v_normal;
        varying vec4 v_ink;
        void main(){
            highp vec3 ray=normalize(v_ray);
            vec3 normal=normalize(v_normal);
            float face=clamp(-dot(normal,ray),0.0,1.0);
            float rim=1.0-face;
            vec3 color=v_ink.rgb;
            if(v_ink.a<0.5){
                // Photosphere, darker towards the limb with an incandescent outer edge.
                color*=vec3(1.0,1.0-0.38*rim*rim,1.0-0.65*rim);
                color+=vec3(0.06,0.07,0.06)*face+vec3(0.09,0.46,0.26)*pow(rim,11.0);
            }else if(v_ink.a<2.5){
                bool planet=v_ink.a<1.5;
                vec3 lightDir=normalize(u_sun.xyz+vec3(0.0,0.22,0.0)-ray*0.60);
                float day=dot(normal,lightDir);
                if(planet)day=mix(day,-1.0,u_eclipse.w*0.92);
                float sunlit=smoothstep(-0.15,0.37,day);
                float shade=0.11+0.19*sunlit+0.78*max(0.0,day);
                color=color*shade+vec3(0.022,0.028,0.061)*(1.0-sunlit);
                if(planet)color+=v_ink.rgb*(v_ink.a-1.0)*1.63;
                vec3 shell=planet?limbColor():vec3(0.44,0.59,0.95);
                float atmosphere=(planet?1.0:0.51)*(0.18+0.82*sunlit);
                color+=shell*atmosphere*(0.39*rim*rim+0.94*pow(rim,5.0));
                color+=vec3(1.0,0.91,0.77)*atmosphere*pow(rim,12.0);
                if(planet && u_eclipse.w>0.0)
                    color+=vec3(1.0,0.74,0.35)*u_eclipse.w*(0.42*pow(rim,4.0)+1.15*pow(rim,10.0));
            }
            if(v_ink.a>0.5){
                float air=mix(0.045,0.38,1.0-smoothstep(0.02,0.61,ray.y));
                if(v_ink.a<1.5)air*=mix(1.0,0.35,u_eclipse.w);
                color=mix(color,vec3(0.235,0.325,0.52),air);
            }
            gl_FragColor=vec4(clouds(ray,color),1.0);
        }
        """;
}
