package dimension;

/** Two-sided translucent energy shell. Mesh coordinates keep the cell seams
 * and shutdown front attached to the emitter as the camera moves. */
final class ShieldShader {
    static final String VERT=Atmosphere.VERT+"""
        attribute vec3 a_point;
        attribute vec2 a_cell;
        uniform mat4 u_view;
        uniform highp vec4 u_sphere;
        uniform highp vec4 u_phase;
        varying vec3 v_normal;
        varying vec2 v_cell;
        varying float v_height;
        void main(){
            v_cell=a_cell;
            v_normal=a_point;
            vec3 p=u_sphere.xyz+a_point*u_sphere.w;
            if(a_cell.x<0.0){
                float width=clamp(u_sphere.w*0.011,0.06,0.19);
                vec2 dir=mat2(u_phase.z,-u_phase.w,u_phase.w,u_phase.z)*a_point.xz;
                p.xz=u_sphere.xz+dir*(u_sphere.w+width*(a_cell.x+2.0));
            }
            v_height=p.y;
            v_site=p.xz;
            gl_Position=u_view*vec4(p,1.0);
        }
        """;
    static final String FRAG=Atmosphere.FRAG+"""
        uniform highp vec4 u_phase;
        uniform highp vec4 u_eye;
        uniform vec4 u_team;
        varying vec3 v_normal;
        varying vec2 v_cell;
        varying float v_height;
        void main(){
            if(v_height < -0.06)discard;
            float fog=1.0-obscured();
            float off=u_phase.y;
            vec3 team=mix(u_team.rgb,vec3(1.0),u_team.w*0.82);
            if(v_cell.x<0.0){
                float line=1.0-smoothstep(0.29,1.0,abs(v_cell.x+2.0));
                gl_FragColor=vec4(mix(team,vec3(1.0),0.26),line*0.88*fog*(1.0-off));
                return;
            }
            vec3 n=normalize(v_normal);
            vec3 eye=normalize(u_eye.xyz-v_normal*u_eye.w);
            float facing=dot(n,eye);
            float edge=1.0-abs(facing);
            float rim=edge*edge*edge;
            float contour=1.0-smoothstep(0.015,0.14,abs(facing));
            float grid=1.0-smoothstep(0.012,0.085,v_cell.x);
            float tide=sin(12.0*n.y+2.0*n.z-1.34*u_phase.x+0.85*sin(5.0*n.x+u_phase.x));
            float scan=smoothstep(0.78,1.0,tide);
            float pulse=0.5+0.5*sin(u_phase.x*1.9+v_cell.y*6.283);
            float foot=1.0-smoothstep(0.0,0.42,v_height);
            // De-energize from the crown down. A thin front passes through
            // neighboring cells at slightly different times before they vanish.
            float front=1.24-1.78*off-n.y-0.16*(v_cell.y-0.5);
            float alive=smoothstep(-0.08,0.065,front)*(1.0-0.62*off);
            float spark=1.0-smoothstep(0.0,0.115,abs(front));
            float light=0.065+0.045*scan+0.026*pulse+0.38*rim+0.47*contour;
            light+=grid*(0.10+0.13*scan+0.088*pulse)+0.18*foot+0.38*spark+u_team.w*0.22;
            // A camera inside the shield sees a much fainter inner surface.
            float strength=facing<0.0?0.42:1.0;
            vec3 color=mix(team,vec3(1.0),clamp(0.04+0.32*contour+0.14*grid+0.42*spark,0.0,1.0));
            gl_FragColor=vec4(color,min(light,0.94)*alive*strength*fog);
        }
        """;
}
