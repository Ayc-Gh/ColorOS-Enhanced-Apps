// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.oshin.windowcapture;

import java.util.Arrays;
import java.util.Objects;
import java.util.Set;
import java.util.function.UnaryOperator;

/** Mirrors the OEM compound-LUT contrast interpolation for anonymous file handles. */
final class CameraFilterPolicy {
    @FunctionalInterface interface ContrastMapping { String map(String filter,int strength); }
    private CameraFilterPolicy() {}
    static boolean targetsGroup(String group){
        if(group==null)return false;
        int separator=group.indexOf('-');
        String mode=separator<0?group:group.substring(0,separator);
        return "photo".equals(mode)||"portrait".equals(mode)||"commonVideo".equals(mode);
    }
    static int clamp(int strength){return Math.max(0,Math.min(100,strength));}
    static float factor(int strength){int level=clamp(strength);return (level<50?level:level-50)/50f;}
    static String[] contrastLuts(String name,int strength,Set<String> available){
        if(name==null||!name.startsWith("blackandwhite_HC_")||!name.endsWith(".bin")||!available.contains(name))return null;
        String base=name.substring(0,name.length()-4),low=base+"_0.bin",high=base+"_1.bin";
        if(!available.contains(low)||!available.contains(high))return null;
        return clamp(strength)<50?new String[]{low,name}:new String[]{name,high};
    }
    static String[] captureParameters(String[] original,UnaryOperator<String> remap,ContrastMapping contrast){
        if(original==null||original.length%2!=0)return original;
        int type=-1,intensity=-1,factor=-1;
        for(int i=0;i<original.length;i+=2){
            switch(original[i]){
                case "filter_type" -> {if(type>=0)return original;type=i;}
                case "filter_intensity" -> {if(intensity>=0)return original;intensity=i;}
                case "filter_lut_intp_factor" -> {if(factor>=0)return original;factor=i;}
                case null, default -> {}
            }
        }
        if(type<0)return original;
        String value=original[type+1],mapped=remap.apply(value);
        if(Objects.equals(value,mapped))return original;
        int strength=100;
        if(intensity>=0)try{strength=Integer.parseInt(original[intensity+1]);}catch(NumberFormatException ignored){}
        String pair=contrast.map(value,strength);
        if(pair==null){
            String[] result=original.clone();result[type+1]=mapped;return result;
        }
        int length=original.length;
        if(intensity<0){intensity=length;length+=2;}
        if(factor<0){factor=length;length+=2;}
        String[] result=Arrays.copyOf(original,length);
        result[type+1]=pair;
        result[intensity]="filter_intensity";result[intensity+1]="100";
        result[factor]="filter_lut_intp_factor";result[factor+1]=Float.toString(factor(strength));
        return result;
    }
}
