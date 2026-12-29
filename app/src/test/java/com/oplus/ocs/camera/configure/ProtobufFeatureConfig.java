// SPDX-License-Identifier: AGPL-3.0-or-later
// Offline projection. Only the six indexed strings and camera/mode/type hierarchy are represented.
package com.oplus.ocs.camera.configure;

import java.util.*;

public final class ProtobufFeatureConfig {
    public record Feature(int getFeatureNameIndex, int getFeatureKeyNameIndex,
                          int getFeatureValueRangeIndex, int getFeatureDefaultValueIndex,
                          int getEntryTypeIndex, int getFeatureValueTypeIndex) {
        public static Builder newBuilder() { return new Builder(); }
        public static final class Builder {
            int name,key,range,fallback,entry,type;
            public void setFeatureNameIndex(int i) { name=i; }
            public void setFeatureKeyNameIndex(int i) { key=i; }
            public void setFeatureValueRangeIndex(int i) { range=i; }
            public void setFeatureDefaultValueIndex(int i) { fallback=i; }
            public void setEntryTypeIndex(int i) { entry=i; }
            public void setFeatureValueTypeIndex(int i) { type=i; }
            public Feature build(){return new Feature(name,key,range,fallback,entry,type);}
        }
    }

    public record CameraTypeFeatureTable(List<Feature> getFeatureListList) {
        public CameraTypeFeatureTable { getFeatureListList=List.copyOf(getFeatureListList); }
        public Builder toBuilder(){return new Builder(new ArrayList<>(getFeatureListList));}
        public record Builder(List<Feature> rows) {
            public void addFeatureList(Feature value){rows.add(value);}
            public CameraTypeFeatureTable build(){return new CameraTypeFeatureTable(rows);}
        }
    }

    public record ModeFeatureTable(Map<Integer,CameraTypeFeatureTable> getCameraTypeFeatureTablesMap) {
        public ModeFeatureTable { getCameraTypeFeatureTablesMap=Map.copyOf(getCameraTypeFeatureTablesMap); }
        public Builder toBuilder(){return new Builder(new HashMap<>(getCameraTypeFeatureTablesMap));}
        public record Builder(Map<Integer,CameraTypeFeatureTable> types) {
            public void putCameraTypeFeatureTables(int key, CameraTypeFeatureTable value){types.put(key,value);}
            public ModeFeatureTable build(){return new ModeFeatureTable(types);}
        }
    }

    public record CameraFeatureTable(Map<String,ModeFeatureTable> getModeFeatureTablesMap) {
        public CameraFeatureTable { getModeFeatureTablesMap=Map.copyOf(getModeFeatureTablesMap); }
        public Builder toBuilder(){return new Builder(new HashMap<>(getModeFeatureTablesMap));}
        public record Builder(Map<String,ModeFeatureTable> modes) {
            public void putModeFeatureTables(String key, ModeFeatureTable value){modes.put(key,value);}
            public CameraFeatureTable build(){return new CameraFeatureTable(modes);}
        }
    }

    public record FeatureTable(List<String> getStrPoolList, CameraFeatureTable getCameraFeatureTable) {
        public FeatureTable { getStrPoolList=List.copyOf(getStrPoolList); }
        public Builder toBuilder(){return new Builder(getStrPoolList,getCameraFeatureTable);}
        public static final class Builder {
            List<String> pool;
            CameraFeatureTable camera;
            Builder(List<String> pool,CameraFeatureTable camera){
                this.pool=new ArrayList<>(pool);
                this.camera=camera;
            }
            public void addStrPool(String text){pool.add(text);}
            public void setCameraFeatureTable(CameraFeatureTable value){camera=value;}
            public FeatureTable build(){return new FeatureTable(pool,camera);}
        }
    }
}
