package com.stoep.tv;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Sample cameras for trying Stoep without a helper. Photos only: there is no live video in the demo. */
final class Demo {
    private Demo() {}

    static final String[] IDS = {"demo-front-door", "demo-porch", "demo-backyard", "demo-patio"};
    private static final String[] NAMES = {"Front door", "Porch", "Backyard", "Patio"};
    private static final int[] PHOTOS = {
            R.drawable.demo_front_door, R.drawable.demo_porch, R.drawable.demo_backyard, R.drawable.demo_patio};
    // battery, plugged in, battery level, snapshot age in seconds
    private static final boolean[] BATTERY = {false, true, true, true};
    private static final boolean[] POWERED = {true, false, true, false};
    private static final int[] LEVEL = {-1, 64, 100, 81};
    private static final int[] AGE_S = {6, 180, 20, 480};

    static JSONArray cameras() {
        JSONArray a = new JSONArray();
        try {
            for (int i = 0; i < IDS.length; i++) {
                JSONObject c = new JSONObject();
                c.put("id", IDS[i]);
                c.put("name", NAMES[i]);
                c.put("battery", BATTERY[i]);
                c.put("powered", POWERED[i]);
                if (LEVEL[i] >= 0) c.put("batteryLevel", LEVEL[i]);
                else c.put("batteryLevel", JSONObject.NULL);
                c.put("liveTile", false);
                c.put("offline", false);
                c.put("refreshSeconds", 3600);
                a.put(c);
            }
        } catch (JSONException ignored) {
        }
        return a;
    }

    static int index(String id) {
        for (int i = 0; i < IDS.length; i++) if (IDS[i].equals(id)) return i;
        return -1;
    }

    static int photo(String id) {
        int i = index(id);
        return i < 0 ? 0 : PHOTOS[i];
    }

    static int ageSeconds(String id) {
        int i = index(id);
        return i < 0 ? 0 : AGE_S[i];
    }
}
