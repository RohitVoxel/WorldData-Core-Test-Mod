package net.worlddata.benchmark.common.check;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class BlockNameTable {

    private final Map<String, Integer> index = new HashMap<>();
    private final List<String> names = new ArrayList<>();

    public int intern(String name) {
        Integer known = index.get(name);
        if (known != null) return known;
        int next = names.size();
        names.add(name);
        index.put(name, next);
        return next;
    }

    public String name(int id) {
        return names.get(id);
    }

    public int size() {
        return names.size();
    }
}
