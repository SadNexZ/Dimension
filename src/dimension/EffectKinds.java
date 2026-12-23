package dimension;

import mindustry.content.Fx;
import mindustry.entities.Effect;
import mindustry.entities.effect.*;
import java.util.IdentityHashMap;
import java.util.Locale;

// effect router

final class EffectKinds {
    enum Kind { none, ground, wave, block, exhaust, smoke, burst, muzzle, beam, trail, spark, unit, status, shield, launch, other }
    private final IdentityHashMap<Effect,Kind> kinds=new IdentityHashMap<>();
    final IdentityHashMap<Effect,String> names=new IdentityHashMap<>();
    EffectKinds(){
        try{
            for(var field:Fx.class.getFields()){
                if(field.get(null) instanceof Effect e){
                    String name=field.getName();
                    names.put(e,name);
                    kinds.put(e,style(name));
                }
            }
        }catch(IllegalAccessException ex){throw new IllegalStateException(ex);}
    }
    Kind get(Effect e){
        Kind k=kinds.get(e);
        if(k!=null)return k;
        if(e instanceof ExplosionEffect)return Kind.burst;
        if(e instanceof WaveEffect)return Kind.wave;
        return Kind.other;
    }
    static Kind style(String name){
        String n=name.toLowerCase(Locale.ROOT);
        return switch(n){
            case "none" -> Kind.none;
            case "unitdrop","unitland","unitlandsmall","unitdust","crawldust","ripple","bubble","airbubble",
                 "corelanddust","podlanddust","neoplasmsplat","breakprop","lava","landshock","minewallsmall",
                 "minesmall","mine","minebig","minehuge","mineimpact","unitmine","debugrect" -> Kind.ground;
            case "blockcrash","corebuildblock","placeblock","breakblock","tapblock","upgradecore","upgradecorebloom",
                 "select","payloaddeposit","payloadreceive","healblock","healblockfull","rotateblock","lightblock",
                 "overdriveblockfull","dooropen","dooropenlarge","doorclose","doorcloselarge","corelaunchconstruct",
                 "conveyorpoof","coreburn","generate","turbinegenerate" -> Kind.block;
            case "shootpayloaddriver","instshoot","railshoot","lancerlasershoot","lancerlasercharge",
                 "lancerlaserchargebegin","greenlasercharge","greenlaserchargesmall","lightningcharge","lightningshoot",
                 "thoriumshoot","sparkshoot" -> Kind.muzzle;
            case "chainlightning","chainemp","lightning","pointbeam","debugline","unitspirit","itemtransfer","regensuppressseek" -> Kind.beam;
            case "shieldapply","shieldbreak","arcshieldbreak","unitshieldbreak","absorb","forceshrink" -> Kind.shield;
            case "burning","freezing","melting","wet","muddy","sapped","electrified","sporeslowed","oily",
                 "overdriven","overclocked","heal","neoplasmheal","regenparticle","regensuppressparticle" -> Kind.status;
            case "fire","firehit","fireremove","ballfire","fuelburn","magmasmoke","fireballsmoke","firesmoke",
                 "incinerateslag","plasticburn","steam","ventsteam","drillsteam","fluxvapor","corrosionvapor",
                 "vapor","vaporsmall","neoplasiasmoke","heatreactorsmoke",
                 "surgecrucismoke","reactorsmoke","producesmoke","smeltsmoke","coalsmeltsmoke","formsmoke",
                 "steamcoolsmoke","blockexplosionsmoke" -> Kind.exhaust;
            case "unitspawn","unitcapkill","unitenvkill","unitcontrol","unitdespawn","unitwreck","spawn","unitassemble",
                 "unitpickup","pickup","dropitem","legdestroy","teleport","teleportout","teleportactivate" -> Kind.unit;
            case "launch","launchaccelerator","launchpod","padlaunch" -> Kind.launch;
            case "movecommand","attackcommand","commandsend","squarewaveeffect","dynamicspikes" -> Kind.wave;
            case "greenbomb","instbomb","scathelight","scathelightsmall","titanlightsmall","scatheslash" -> Kind.burst;
            default -> {
                if(n.contains("wave"))yield Kind.wave;
                if(n.contains("trail"))yield Kind.trail;
                if(n.contains("smoke") || n.contains("cloud"))yield Kind.smoke;
                if(n.contains("explosion"))yield Kind.burst;
                if(n.startsWith("shoot") || n.startsWith("casing"))yield Kind.muzzle;
                if(n.contains("hit") || n.contains("spark") || n.startsWith("pulverize") || n.equals("despawn"))yield Kind.spark;
                yield Kind.other;
            }
        };
    }
}
