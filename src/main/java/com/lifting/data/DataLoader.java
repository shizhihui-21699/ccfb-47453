package com.lifting.data;

import com.lifting.domain.BoomChart;
import com.lifting.domain.Crane;
import com.lifting.domain.EquipmentCatalog;
import com.lifting.domain.Pad;
import com.lifting.domain.RadiusCapacity;
import com.lifting.domain.Sling;
import com.lifting.json.Json;
import com.lifting.util.Resources;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** 从 data/cranes.json 加载吊车性能表、索具与垫板目录。 */
public final class DataLoader {

    private DataLoader() {
    }

    public static EquipmentCatalog loadCatalog() {
        return loadCatalog(Resources.readDataText("cranes.json"));
    }

    @SuppressWarnings("unchecked")
    public static EquipmentCatalog loadCatalog(String json) {
        Map<String, Object> root = Json.parseObject(json);

        List<Crane> cranes = new ArrayList<>();
        for (Object co : Json.asList(root.get("cranes"))) {
            Map<String, Object> cm = Json.asMap(co);
            List<BoomChart> charts = new ArrayList<>();
            for (Object bo : Json.asList(cm.get("charts"))) {
                Map<String, Object> bm = Json.asMap(bo);
                double boom = Json.dbl(bm, "boomLengthM");
                BoomChart.Builder builder = BoomChart.builder(boom);
                for (Object ro : Json.asList(bm.get("rows"))) {
                    List<Object> row = (List<Object>) ro;
                    double radius = ((Number) row.get(0)).doubleValue();
                    double capacity = ((Number) row.get(1)).doubleValue();
                    builder.row(radius, capacity);
                }
                charts.add(builder.build());
            }
            cranes.add(new Crane(
                    Json.str(cm, "id"),
                    Json.str(cm, "name"),
                    Json.str(cm, "type"),
                    Json.dbl(cm, "operatingWeightT"),
                    Json.dbl(cm, "pivotHeightM"),
                    Json.dbl(cm, "outriggerHalfXm"),
                    Json.dbl(cm, "outriggerHalfYm"),
                    Json.dbl(cm, "defaultPadLengthM"),
                    Json.dbl(cm, "defaultPadWidthM"),
                    List.copyOf(charts)));
        }

        List<Sling> slings = new ArrayList<>();
        for (Object so : Json.asList(root.get("slings"))) {
            Map<String, Object> sm = Json.asMap(so);
            slings.add(new Sling(Json.str(sm, "id"), Json.str(sm, "name"), Json.dbl(sm, "wllPerLegT")));
        }

        List<Pad> pads = new ArrayList<>();
        for (Object po : Json.asList(root.get("pads"))) {
            Map<String, Object> pm = Json.asMap(po);
            pads.add(new Pad(Json.str(pm, "id"), Json.str(pm, "name"),
                    Json.dbl(pm, "lengthM"), Json.dbl(pm, "widthM")));
        }

        return new EquipmentCatalog(List.copyOf(cranes), List.copyOf(slings), List.copyOf(pads));
    }
}
