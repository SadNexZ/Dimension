package dimension;

import arc.Core;
import arc.math.Mathf;
import arc.scene.ui.layout.Table;
import mindustry.Vars;
import mindustry.gen.Icon;
import mindustry.ui.dialogs.BaseDialog;
import mindustry.ui.dialogs.SettingsMenuDialog.SettingsTable;
import mindustry.ui.dialogs.SettingsMenuDialog.StringProcessor;

// graph option
final class GraphicsOptions {
    static final String MODE="dimension-camera", FOV="dimension-fov", TURN="dimension-turn",
        EDGE="dimension-edge-scroll", SMOOTH="dimension-smooth-camera", RANGE="dimension-range", FOG="dimension-fog",
        RES="dimension-resolution", DETAIL="dimension-detail", FX="dimension-effects",
        WATER="dimension-water", SKY="dimension-sky", STATS="dimension-stats",
        REMOVAL="dimension-removal-transparency", GHOST="dimension-ghost-transparency";
    static final int ORBIT=0, FIRST=1, RTS=2, ALL=3;
    static final String[] modesRu={"Орбита","Первое лицо","Стратегия","Обзор 360°"};
    static final String[] modesEn={"Orbit","First person","Strategy","360° view"};
    static boolean russian(){
        return Core.bundle!=null && Core.bundle.getLocale()!=null && "ru".equals(Core.bundle.getLocale().getLanguage());
    }
    static String tr(String ru,String en){return russian()?ru:en;}
    static String name(int mode){return (russian()?modesRu:modesEn)[Mathf.clamp(mode,0,3)];}
    static int read(String key,int value,int min,int max){
        return Core.settings==null?value:Mathf.clamp(Core.settings.getInt(key,value),min,max);
    }
    static int mode(){return read(MODE,ORBIT,ORBIT,ALL);}
    static int range(){return read(RANGE,64,24,128);}
    static int fog(){return read(FOG,2,0,3);}
    static int resolution(){return read(RES,100,50,100);}
    static int detail(){return read(DETAIL,1,0,2);}
    static int effects(){return read(FX,2,0,2);}
    static int water(){return read(WATER,2,0,2);}
    static int sky(){return read(SKY,2,0,2);}
    static int removalTransparency(){return read(REMOVAL,75,0,100);}
    static int ghostTransparency(){return read(GHOST,35,0,100);}
    static float turn(){return read(TURN,100,40,200)*.01f;}
    static int fov(){return read(FOV,74,50,105);}
    static boolean edge(){return Core.settings==null || Core.settings.getBool(EDGE,true);}
    static boolean smooth(){return Core.settings==null || Core.settings.getBool(SMOOTH,true);}
    static boolean stats(){return Core.settings!=null && Core.settings.getBool(STATS,false);}

    static String modDescription(){
        return tr(
            "Трёхмерный вид Mindustry с моделями построек и юнитов, радиусами турелей, голограммами, мостами, водой, небом, затмениями, освещением, щитами и рельефом. F7 переключает 3D, F10 меняет камеру, F6 открывает настройки 3D. Зажмите СКМ и крутите колесо для зума.",
            "Explore Mindustry in 3D with building and unit models, turret ranges, holograms, bridges, animated water, sky, eclipses, lighting, shields and terrain. F7 toggles 3D, F10 cycles cameras and F6 opens 3D settings. Hold the middle button and scroll to zoom.");
    }
    static void register(){
        var mod=Vars.mods==null?null:Vars.mods.getMod("dimension-view");
        if(mod!=null && mod.meta!=null)mod.meta.description=modDescription();
        Vars.ui.settings.addCategory("Dimension 3D",Icon.layers,t->{
            populate(t);
            // F10, presets and language changes can update labels while the menu is closed.
            Vars.ui.settings.shown(()->{
                var active=Vars.mods==null?null:Vars.mods.getMod("dimension-view");
                if(active!=null && active.meta!=null)active.meta.description=modDescription();
                t.getSettings().clear();
                populate(t);
            });
        });
    }
    private static final class OptionsDialog extends BaseDialog {
        OptionsDialog(){super("Dimension 3D   ·   F6");}
    }
    static boolean showing(){
        return Core.scene!=null && Core.scene.getDialog() instanceof OptionsDialog;
    }
    static void open(){
        BaseDialog d=new OptionsDialog();
        var prefs=new SettingsTable();
        populate(prefs);
        var column=new Table();
        column.add(prefs).pad(8);
        d.cont.pane(column).grow().get().setScrollingDisabled(true,false);
        d.addCloseButton();
        d.show();
    }
    private static void header(SettingsTable t,String id,String text){
        t.getSettings().add(new SettingsTable.Setting("dimension-heading-"+id){
            @Override public void add(SettingsTable table){
                table.add("[accent]"+text+"[]").left().padTop(14).padBottom(5).row();
            }
        });
    }
    private static void slider(SettingsTable t,String key,String label,String help,int initial,int min,int max,int step,StringProcessor fmt){
        Core.settings.defaults(key,initial);
        var s=new SettingsTable.SliderSetting(key,initial,min,max,step,fmt,null);
        s.title=label;
        s.description=help;
        t.getSettings().add(s);
    }
    private static void check(SettingsTable t,String key,String label,boolean initial){
        Core.settings.defaults(key,initial);
        var s=new SettingsTable.CheckSetting(key,initial,null);
        s.title=label;
        t.getSettings().add(s);
    }
    static void preset(int level){
        Core.settings.put(RES,level==0?75:100);
        Core.settings.put(RANGE,level==0?40:level==1?64:96);
        Core.settings.put(FOG,2);
        Core.settings.put(Terrain.setting,level);
        Core.settings.put(DETAIL,level);
        Core.settings.put(FX,level==0?1:2);
        Core.settings.put(WATER,level==0?1:2);
        Core.settings.put(SKY,level==0?1:2);
    }
    private static void presets(SettingsTable t){
        t.getSettings().add(new SettingsTable.Setting("dimension-presets"){
            @Override public void add(SettingsTable table){
                table.table(row->{
                    String[] names={tr("Быстро","Fast"),tr("Баланс","Balanced"),tr("Качество","Quality")};
                    for(int i=0;i<names.length;i++){
                        int level=i;
                        row.button(names[i],()->{
                            preset(level);
                            table.rebuild();
                        }).growX().height(46).pad(2);
                    }
                }).fillX().padBottom(4).row();
            }
        });
    }
    private static StringProcessor choice(String... labels){
        return n->labels[Mathf.clamp(n,0,labels.length-1)];
    }
    static void populate(SettingsTable t){
        String off=tr("Выкл.","Off");
        var density=choice(off,tr("Обычная","Normal"),tr("Высокая","High"));
        header(t,"view",tr("Камера   ·   F10","Camera   ·   F10"));
        slider(t,MODE,tr("Режим","Mode"),
            tr("F10 переключает камеры. F9 переключает пилота и свободный обзор.",
               "F10 cycles modes. F9 switches between pilot and free movement."),0,0,3,1,GraphicsOptions::name);
        slider(t,FOV,tr("Поле зрения","Field of view"),
            tr("Для первого лица и режима 360°.","Used by first person and 360° view."),74,50,105,1,i->i+"°");
        slider(t,TURN,tr("Чувствительность","Look sensitivity"),
            tr("Зажмите СКМ и двигайте мышь для поворота. Прокрутка с зажатой СКМ меняет дистанцию.",
               "Hold the middle button and drag to rotate or scroll to change distance."),100,40,200,5,i->i+"%");
        check(t,EDGE,tr("Прокрутка у края экрана в стратегии","Strategy edge scrolling"),true);
        check(t,SMOOTH,tr("Плавная камера и зум","Smooth camera and zoom"),true);
        header(t,"quality",tr("Графика 3D","3D graphics"));
        presets(t);
        slider(t,RES,tr("Разрешение сцены","Render scale"),
            tr("Снижение разрешения не затрагивает интерфейс.",
               "The interface always uses its original resolution."),100,50,100,5,i->i+"%");
        slider(t,RANGE,tr("Дальность прорисовки","View distance"),
            tr("Радиус в клетках. Дальние планы требуют больше ресурсов.",
               "Radius in tiles. Longer distances require more rendering work."),64,24,128,8,i->i+tr(" кл."," tiles"));
        slider(t,FOG,tr("Туман у горизонта","Horizon fog"),
            tr("Скрывает границу отрисовки и край карты. Не изменяет туман войны.",
               "Softens draw and map boundaries. Gameplay fog of war is unaffected."),2,0,3,1,
            choice(off,tr("Лёгкий","Light"),tr("Средний","Medium"),tr("Густой","Thick")));
        slider(t,Terrain.setting,tr("Детализация поверхности","Ground detail"),
            tr("Трава, камни и рельеф. Высокая детализация увеличивает дальность.",
               "Grass, stones and surface relief. High increases their range."),1,0,2,1,density);
        slider(t,DETAIL,tr("Детали объектов","Object detail"),
            tr("Дальность отрисовки пластин ленты, объёмных грузов и выхлопа двигателей.",
               "Detail range for belt plates, cargo models and engine plumes."),1,0,2,1,
            choice(tr("Низкие","Low"),tr("Средние","Medium"),tr("Высокие","High")));
        slider(t,FX,tr("Эффекты","Effects"),
            tr("В минимальном режиме сохраняются простые снаряды и луч добычи.",
               "Minimal mode keeps basic projectiles and mining beams."),2,0,2,1,
            choice(tr("Минимум","Minimal"),tr("Умеренные","Reduced"),tr("Все","Full")));
        slider(t,WATER,tr("Поверхность воды","Water surface"),
            tr("Рябь снижает нагрузку. Волны добавляют объём, пену у берега и блики на дне.",
               "Ripples cost less. Waves add height, shore foam and light patterns on the bottom."),2,0,2,1,
            choice(tr("Статичная","Static"),tr("Рябь","Ripples"),tr("Волны","Waves")));
        slider(t,SKY,tr("Небо","Sky"),
            tr("Звёзды, соседняя планета и астероиды. Облака медленно движутся над горизонтом.",
               "Stars, the neighbouring planet and asteroids. Clouds drift over the horizon."),2,0,2,1,
            choice(tr("Градиент","Gradient"),tr("Космос","Space"),tr("Космос и облака","Space and clouds")));
        check(t,STATS,tr("Показывать FPS и разрешение 3D","Show FPS and 3D resolution"),false);
        header(t,"plans",tr("Строительство","Construction"));
        slider(t,REMOVAL,tr("Прозрачность области удаления","Removal area transparency"),
            tr("Зажмите ПКМ и протяните рамку. При 100% разметка удаления скрыта.",
               "Drag with the right mouse button. 100% hides the removal overlay."),75,0,100,5,i->i+"%");
        slider(t,GHOST,tr("Прозрачность голограмм","Hologram transparency"),
            tr("Модель под курсором, линии и планы строительства. При 100% голограммы скрыты.",
               "Placement, lines and queued building previews. 100% hides the holograms."),35,0,100,5,i->i+"%");
        t.rebuild();
    }
}
