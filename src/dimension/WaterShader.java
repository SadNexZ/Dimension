package dimension;

import arc.graphics.Pixmap;
import arc.graphics.Texture;
import static java.lang.Math.*;

/** Tile-independent waves on a periodic height field. The texture is created once per view. */
final class WaterShader {
    private static int channel(double v){return (int)max(0,min(255,128+v*127));}
    static Texture texture(){
        final int size=256,mask=size-1;
        float[] heights=new float[size*size];
        Pixmap pixels=new Pixmap(size,size);
        try{
            for(int j=0;j<size;j++)for(int i=0;i<size;i++){
                double x=i*(2*PI/size),y=j*(2*PI/size);
                double a=x+.11*sin(x+2*y)+.05*sin(3*x-y);
                double b=y+.09*sin(2*x+y)+.035*cos(3*x-3*y)+.018*sin(5*x+2*y);
                heights[j*size+i]=(float)(.36*sin(2*a+7*b)+.26*cos(3*a-12*b)+.19*sin(6*a+16*b)+
                    .14*cos(7*a-21*b)+.11*sin(3*a+28*b)+.08*cos(12*a+26*b)+.06*sin(17*a-32*b));
            }
            for(int j=0;j<size;j++)for(int i=0;i<size;i++){
                int k=j*size+i;
                double dx=heights[j*size+((i+1)&mask)]-heights[j*size+((i-1)&mask)];
                double dy=heights[((j+1)&mask)*size+i]-heights[((j-1)&mask)*size+i];
                double x=i*(2*PI/size),y=j*(2*PI/size);
                double pattern=.34*sin(5*x+4*y+sin(2*x-y))+.29*cos(6*y-4*x+cos(3*y))+
                    .22*sin(9*x+2*y)+.16*cos(11*y-3*x)+.09*sin(15*x-9*y);
                pixels.set(i,j,channel(dx*5.2)<<24|channel(dy*1.95)<<16|
                    channel(heights[k]*1.18)<<8|channel(pattern*1.15));
            }
            Texture texture=new Texture(pixels,true);
            texture.setWrap(Texture.TextureWrap.repeat);
            texture.setFilter(Texture.TextureFilter.mipMapLinearLinear,Texture.TextureFilter.linear);
            return texture;
        }finally{pixels.dispose();}
    }
    static final String VERT=Atmosphere.VERT+"""
        attribute vec2 a_site;
        attribute vec4 a_water;
        attribute float a_lift;
        uniform mat4 u_view;
        uniform highp vec3 u_eye;
        uniform highp float u_time;
        uniform float u_full;
        varying vec4 v_water;
        varying float v_near;
        void main(){
            v_water=a_water;
            v_site=vec2(a_site.x,-a_site.y);
            vec3 p=vec3(v_site.x,0.0,v_site.y);
            v_near=1.0-smoothstep(16.0,48.0,distance(p,u_eye));
            if(u_full>0.5){
                float h=0.018*sin(dot(v_site,vec2(0.87,2.41))+1.75*u_time)
                    +0.011*sin(dot(v_site,vec2(2.16,-1.65))+1.31*u_time)
                    +0.007*sin(dot(v_site,vec2(-1.74,4.56))+2.34*u_time);
                p.y=h*a_lift*v_near*(0.55+0.65*a_water.x);
            }
            gl_Position=u_view*vec4(p,1.0);
            // Leave the original flat land masks and ore decals in front at the shoreline.
            gl_Position.z+=0.00000048*gl_Position.w;
        }
        """;
    static final String FRAG=Atmosphere.FRAG+"""
        varying vec4 v_water;
        varying float v_near;
        uniform highp vec3 u_eye;
        uniform highp vec4 u_look;
        uniform highp vec4 u_bounds;
        uniform highp float u_time;
        uniform float u_full;
        uniform sampler2D u_waves;
        void main(){
            highp vec2 site=vec2(v_site.x,-v_site.y);
            if(any(lessThan(site,u_bounds.xy)) || any(greaterThan(site,u_bounds.zw)))discard;
            highp vec3 eye=mix(u_look.xyz,u_eye-vec3(v_site.x,0.0,v_site.y),u_look.w);
            vec3 look=normalize(eye);
            highp vec2 uv=v_site*0.119;
            vec4 a=texture2D(u_waves,uv+u_time*vec2(0.007,0.024))*2.0-1.0;
            vec4 b=texture2D(u_waves,mat2(1.34,-0.45,0.45,1.34)*uv+
                vec2(0.015*a.a,0.012*a.b)+u_time*vec2(-0.012,-0.019))*2.0-1.0;
            float height=0.66*a.b+0.42*b.b;
            vec2 slope=0.74*a.rg+0.48*b.rg;
            float fine=0.0;
            float glow=0.0;
            if(u_full>0.5){
                vec4 c=texture2D(u_waves,mat2(2.72,0.48,-0.48,2.72)*uv+
                    0.016*b.ra+u_time*vec2(0.017,0.032))*2.0-1.0;
                fine=c.b;
                slope+=0.24*c.rg;
                float net=abs(a.a+0.64*b.a+0.2*c.a);
                glow=(1.0-smoothstep(0.0,0.105,net))*smoothstep(-0.22,0.42,b.b-a.b);
            }
            float depth=v_water.x;
            float purple=v_water.y;
            float shallow=1.0-smoothstep(0.0,0.56,depth);
            float shore=1.0-v_water.w;
            vec3 clear=mix(vec3(0.177,0.382,0.612),vec3(0.091,0.173,0.363),smoothstep(0.50,1.0,depth));
            vec3 murky=mix(vec3(0.332,0.249,0.493),vec3(0.155,0.126,0.302),smoothstep(0.50,1.0,depth));
            vec3 water=mix(clear,murky,purple);
            vec3 bottom=mix(vec3(0.390,0.656,0.696),vec3(0.221,0.367,0.442),v_water.z);
            bottom=mix(bottom,vec3(0.383,0.305,0.438),purple);
            vec3 paint=mix(water,bottom,shallow);
            vec3 light=mix(vec3(0.41,0.91,1.0),vec3(0.87,0.61,1.0),purple);
            vec3 normal=normalize(vec3(-0.12*slope.x,1.0,-0.22*slope.y));
            float grazing=1.0-clamp(abs(dot(normal,look)),0.0,1.0);
            paint+=light*(0.07*shore+0.043*a.a+0.062*height+0.039*slope.y+0.013*fine);
            paint+=vec3(0.91,1.0,0.80)*(0.086*glow+0.024*b.a)*shallow*v_near;
            paint=mix(paint,vec3(0.53,0.66,0.83),0.57*grazing*grazing);
            float band=height+0.21*fine+0.22*slope.y;
            float streak=smoothstep(0.40,0.52,band);
            float flash=smoothstep(0.69,0.81,band);
            paint+=(0.14+0.86*v_near)*(light*0.16*streak+vec3(0.33,0.39,0.41)*flash);
            if(u_full>0.5){
                float surge=0.48+0.26*a.a+0.13*b.b+0.09*fine;
                float wave=abs(v_water.w-surge);
                float foam=(1.0-smoothstep(0.018,0.125,wave))*smoothstep(-0.48,0.19,a.b+b.a);
                foam+=0.35*(1.0-smoothstep(0.08,0.38,v_water.w+0.14*fine));
                foam*=1.0-smoothstep(0.78,1.0,v_water.w);
                paint=mix(paint,mix(light,vec3(1.0),0.64),clamp(foam*0.78*v_near,0.0,1.0));
            }
            gl_FragColor=air(vec4(paint,1.0));
        }
        """;
}
