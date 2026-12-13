package redegs.engine.engine.system.component;

import java.util.*;

public class ComponentStore<T> {
    private final Map<Integer, T> components = new HashMap<>();
    /** Bumped on every add/remove, so the scene knows when its cached update order is stale. */
    private int modCount;

    public void add(int entity, T component) {
        components.put(entity, component);
        modCount++;
    }

    public int modCount() {
        return modCount;
    }

    public T get(int entity) {
        return components.get(entity);
    }

    public Collection<T> get() {
        return components.values();
    }

    public void remove(int entity) {
        if (components.remove(entity) != null) modCount++;
    }

    public boolean has(int entity) {
        return components.containsKey(entity);
    }

    public Map<Integer, T> getComponents() {
        return components;
    }

    public List<T> toList() {
        return new ArrayList<>(components.values());
    }

}