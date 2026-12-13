package redegs.engine.engine.system.scene;

import redegs.Engine;
import redegs.engine.engine.system.component.Component;
import redegs.engine.engine.system.component.ComponentStore;
import redegs.engine.engine.system.component.UpdateOrder;
import redegs.engine.graphics.Camera;
import redegs.engine.graphics.Transform;

import java.util.*;

/**
 * Entities and their components.
 *
 * <ul>
 *   <li>Every entity has an {@link EntityInfo} record (name, active, tags). Ids are never reused, so
 *       {@link #isAlive} answers reliably for old ids.</li>
 *   <li>Destroying during play is deferred: the entity stops counting as alive at once (no more
 *       updates, lookups by scripts see it as gone), and its components are removed at the end of the
 *       current update or fixed step. Its children (by Transform parent) go with it.</li>
 *   <li>Components update in a fixed order: by {@link UpdateOrder}, then type name, then entity id.</li>
 *   <li>Lookups by a base type find subclasses too: {@code getComponent(e, PointLightSource.class)}
 *       finds an AreaLightSource.</li>
 * </ul>
 */
public class Scene {
    private static final int MAX_DEPTH = 64;

    public Camera camera;
    private boolean warnedNoCamera = false;

    private int next_entity = 0;
    /** Index = entity id. null: id never used in this scene. */
    private final ArrayList<EntityInfo> entities = new ArrayList<>();
    private final ArrayDeque<Integer> pendingDestroy = new ArrayDeque<>();

    private HashMap<Class<?>, ComponentStore<?>> stores = new HashMap<>();

    /** Update order cache, rebuilt when components are added or removed. */
    private List<Component> updateList = List.of();
    private long updateListStamp = -1;
    /** Store types that are subclasses of a key type (not including the key itself); rebuilt when a store is added. */
    private final Map<Class<?>, List<Class<?>>> subtypeCache = new HashMap<>();
    private int subtypeCacheStores = -1;

    public Scene(Camera camera) {
        this.camera = camera;
    }

    public Scene() {}

    // ------------------------------------------------------------------
    // Updates
    // ------------------------------------------------------------------

    public void Update(double delta_time, double elapsed_time) {
        if (camera != null) {
            // A camera that is also a component in this scene gets OnUpdate below; don't update it twice.
            if (getStore(camera.getClass()).get(camera.getEntity()) != camera) {
                camera.OnUpdate();
            }
            warnedNoCamera = false;
        } else if (!warnedNoCamera) {
            System.err.println("(Scene.Java) No camera has been set for current scene.");
            warnedNoCamera = true;
        }

        for (Component c : updateList()) {
            if (!shouldUpdate(c)) continue;
            c.OnUpdate();
        }
        flushDestroyed();
    }

    /** One fixed step: OnFixedUpdate on every component (only while playing; see EntitySceneManager). */
    public void FixedUpdate(float dt) {
        for (Component c : updateList()) {
            if (!shouldUpdate(c)) continue;
            c.OnFixedUpdate(dt);
        }
        flushDestroyed();
    }

    /** Still in the scene (not removed earlier this frame), entity alive and switched on. */
    private boolean shouldUpdate(Component c) {
        int e = c.getEntity();
        return getStore(c.getClass()).get(e) == c && isActiveInHierarchy(e);
    }

    /** Every component in update order. A snapshot: adding or removing during the loop is safe. */
    public List<Component> updateList() {
        long stamp = stores.size();
        for (ComponentStore<?> s : stores.values()) stamp = stamp * 31 + s.modCount();
        if (stamp == updateListStamp) return updateList;

        List<Map.Entry<Class<?>, ComponentStore<?>>> types = new ArrayList<>(stores.entrySet());
        types.sort(Comparator.<Map.Entry<Class<?>, ComponentStore<?>>>comparingInt(e -> updateOrderOf(e.getKey()))
                .thenComparing(e -> e.getKey().getName()));
        List<Component> list = new ArrayList<>();
        for (var type : types) {
            List<Integer> ids = new ArrayList<>(type.getValue().getComponents().keySet());
            ids.sort(null);
            for (int id : ids) {
                if (type.getValue().get(id) instanceof Component c) list.add(c);
            }
        }
        updateList = Collections.unmodifiableList(list);
        updateListStamp = stamp;
        return updateList;
    }

    public static int updateOrderOf(Class<?> type) {
        UpdateOrder order = type.getAnnotation(UpdateOrder.class);
        return order == null ? 0 : order.value();
    }

    // ------------------------------------------------------------------
    // Entities
    // ------------------------------------------------------------------

    public int createEntity() {
        int id = next_entity++;
        record(id);
        return id;
    }

    @SafeVarargs
    public final <T> int createEntity(T... component) {
        int i = createEntity();
        for (T c : component) {
            addComponent(i, c);
        }
        return i;
    }

    /**
     * Creates an entity with a given id (scene loading keeps ids, because parents and scripts refer to
     * entities by id). Fails if the id was ever used in this scene.
     */
    public int createEntityWithId(int id) {
        if (id < 0) throw new IllegalArgumentException("Negative entity id " + id);
        if (info(id) != null) throw new IllegalStateException("Entity id " + id + " is already used in this scene");
        record(id);
        next_entity = Math.max(next_entity, id + 1);
        return id;
    }

    /**
     * Brings back an entity under its old id (undoing a delete), or creates it with that id if it was
     * never used. Its name, tags and components start empty. Returns false if it is still alive.
     */
    public boolean reviveEntity(int id) {
        if (id < 0) throw new IllegalArgumentException("Negative entity id " + id);
        EntityInfo old = info(id);
        if (old != null && !old.destroyed) return false;
        if (old != null && !old.removed) flushDestroyed();
        record(id);
        next_entity = Math.max(next_entity, id + 1);
        return true;
    }

    /** Destroys just this entity, not its children (undo restores children separately). Editor use, not during play. */
    public void destroyEntityOnly(int entity) {
        EntityInfo info = info(entity);
        if (info == null || info.destroyed) return;
        info.destroyed = true;
        pendingDestroy.add(entity);
        flushDestroyed();
    }

    private EntityInfo record(int id) {
        while (entities.size() <= id) entities.add(null);
        EntityInfo info = new EntityInfo(id);
        entities.set(id, info);
        return info;
    }

    private EntityInfo info(int id) {
        return id >= 0 && id < entities.size() ? entities.get(id) : null;
    }

    /** The entity's record, or null if the id was never used. Dead entities keep their record (isAlive() false). */
    public EntityInfo getEntityInfo(int entity) {
        return info(entity);
    }

    public boolean isAlive(int entity) {
        EntityInfo info = info(entity);
        return info != null && !info.destroyed;
    }

    /** Ids of all living entities, ascending. */
    public List<Integer> entityIds() {
        List<Integer> ids = new ArrayList<>();
        for (EntityInfo info : entities) {
            if (info != null && !info.destroyed) ids.add(info.getId());
        }
        return ids;
    }

    public int entityCount() {
        int n = 0;
        for (EntityInfo info : entities) if (info != null && !info.destroyed) n++;
        return n;
    }

    /**
     * One more than the highest id ever used: loop bound for code that walks ids. Includes dead ids,
     * so check {@link #isAlive}, or use {@link #entityIds()}.
     */
    public int getEntities() {
        return next_entity;
    }

    /** Switched on, and so is every parent above it. */
    public boolean isActiveInHierarchy(int entity) {
        int e = entity;
        for (int depth = 0; depth < MAX_DEPTH; depth++) {
            EntityInfo info = info(e);
            // No record: an id from outside the scene (or a dangling parent) - nothing switches it off.
            if (info != null && (info.destroyed || !info.isActive())) return false;
            Transform t = getStore(Transform.class).get(e);
            if (t == null || t.parent < 0 || t.parent == e) return true;
            e = t.parent;
        }
        return true;
    }

    /** First living entity with this name (lowest id), or -1. */
    public int findByName(String name) {
        if (name == null) return -1;
        for (EntityInfo info : entities) {
            if (info != null && !info.destroyed && name.equals(info.getName())) return info.getId();
        }
        return -1;
    }

    /** Living entities with this tag, ascending. */
    public List<Integer> findAllByTag(String tag) {
        List<Integer> ids = new ArrayList<>();
        for (EntityInfo info : entities) {
            if (info != null && !info.destroyed && info.hasTag(tag)) ids.add(info.getId());
        }
        return ids;
    }

    /**
     * Destroys the entity and everything parented under it. During play the components are removed at
     * the end of the current update/fixed step (or the next one, if called from outside); otherwise at once.
     */
    public void destroyEntity(int entity) {
        if (!isAlive(entity)) return;
        List<Integer> doomed = new ArrayList<>();
        collectTree(entity, doomed, 0);
        for (int id : doomed) {
            EntityInfo info = info(id);
            if (info == null || info.destroyed) continue;
            info.destroyed = true;
            pendingDestroy.add(id);
        }
        if (!Engine.isPlaying()) flushDestroyed();
    }

    private void collectTree(int entity, List<Integer> out, int depth) {
        if (out.contains(entity)) return;
        out.add(entity);
        if (depth >= MAX_DEPTH) return;
        for (int child : Transform.childrenOf(this, entity)) collectTree(child, out, depth + 1);
    }

    /** Removes the components of entities destroyed since the last flush (OnDelete first). */
    public void flushDestroyed() {
        while (!pendingDestroy.isEmpty()) {
            int id = pendingDestroy.poll();
            EntityInfo info = info(id);
            if (info == null || info.removed) continue;
            for (Object o : getComponents(id)) {
                if (o instanceof Component c) {
                    c.OnDelete();
                    c.releaseResources();
                }
                getStore(o.getClass()).remove(id);
            }
            info.removed = true;
        }
    }

    public boolean hasPendingDestroys() {
        return !pendingDestroy.isEmpty();
    }

    // ------------------------------------------------------------------
    // Components
    // ------------------------------------------------------------------

    /** The store for exactly this type (created if missing). Does not include subclasses. */
    @SuppressWarnings("unchecked")
    public <T> ComponentStore<T> getStore(Class<T> type) {
        return (ComponentStore<T>) stores.computeIfAbsent(type, k -> new ComponentStore<>());
    }

    @SuppressWarnings("unchecked")
    public <T> void addComponent(int entity, T component) {
        EntityInfo info = info(entity);
        if (info == null) {
            // Ids made outside this scene (e.g. staged before a scene existed): give them a record.
            if (entity >= 0) {
                record(entity);
                next_entity = Math.max(next_entity, entity + 1);
            }
        } else if (info.destroyed) {
            throw new IllegalStateException("Can't add " + component.getClass().getSimpleName()
                    + " to entity " + entity + ": it has been destroyed");
        }
        getStore((Class<T>) component.getClass()).add(entity, component);
    }

    /** The entity's component of this type, or of a subclass of it; null if none. */
    @SuppressWarnings("unchecked")
    public <T> T getComponent(int entity, Class<T> type) {
        ComponentStore<?> exact = stores.get(type);
        Object c = exact == null ? null : exact.get(entity);
        if (c != null) return (T) c;
        for (Class<?> sub : subtypesOf(type)) {
            c = stores.get(sub).get(entity);
            if (c != null) return (T) c;
        }
        return null;
    }

    public <T> boolean hasComponent(int entity, Class<T> type) {
        return getComponent(entity, type) != null;
    }

    /** Removes the entity's component of this type (or of a subclass). Does not call OnDelete. */
    public <T> void removeComponent(int entity, Class<T> type) {
        Object c = getComponent(entity, type);
        if (c != null) {
            getStore(c.getClass()).remove(entity);
            if (c instanceof Component comp) comp.releaseResources();
        }
    }

    /**
     * This scene is being thrown away (replaced or unloaded): frees what its components own on the GPU.
     * Does not run OnDelete (no game logic runs for a discarded scene).
     */
    public void dispose() {
        for (var store : stores.values()) {
            for (Object o : store.getComponents().values()) {
                if (o instanceof Component c) c.releaseResources();
            }
        }
    }

    /** Every component of this type or a subclass, in entity id order. */
    @SuppressWarnings("unchecked")
    public <T> List<T> getAll(Class<T> type) {
        List<Map.Entry<Integer, T>> found = new ArrayList<>();
        List<Class<?>> types = new ArrayList<>(subtypesOf(type));
        if (stores.containsKey(type)) types.add(type);
        for (Class<?> t : types) {
            for (var e : stores.get(t).getComponents().entrySet()) found.add(Map.entry(e.getKey(), (T) e.getValue()));
        }
        found.sort(Map.Entry.comparingByKey());
        List<T> out = new ArrayList<>(found.size());
        for (var e : found) out.add(e.getValue());
        return out;
    }

    /** Living entities that have all of these component types (subclasses count), ascending. */
    public List<Integer> entitiesWith(Class<?>... types) {
        List<Integer> out = new ArrayList<>();
        if (types.length == 0) return entityIds();
        for (Object c : getAll(types[0])) {
            int e = ((Component) c).getEntity();
            if (!isAlive(e)) continue;
            boolean all = true;
            for (int i = 1; i < types.length && all; i++) all = getComponent(e, types[i]) != null;
            if (all && (out.isEmpty() || out.getLast() != e)) out.add(e);
        }
        return out;
    }

    private List<Class<?>> subtypesOf(Class<?> type) {
        if (subtypeCacheStores != stores.size()) {
            subtypeCache.clear();
            subtypeCacheStores = stores.size();
        }
        return subtypeCache.computeIfAbsent(type, t -> {
            List<Class<?>> subs = new ArrayList<>();
            for (Class<?> k : stores.keySet()) {
                if (k != t && t.isAssignableFrom(k)) subs.add(k);
            }
            subs.sort(Comparator.comparing(Class::getName));
            return subs;
        });
    }

    /**
     * The entity's components in a fixed order: Transform first, then by update order and type name.
     * (Saved files and the inspector list them in this order.)
     */
    public List<?> getComponents(int entity) {
        List<Object> objects = new ArrayList<>();
        for (ComponentStore<?> cs : getStores().values()) {
            var c = cs.get(entity);
            if (c != null) {
                objects.add(c);
            }
        }
        objects.sort(COMPONENT_ORDER);
        return objects;
    }

    private static final Comparator<Object> COMPONENT_ORDER = Comparator
            .<Object>comparingInt(o -> o instanceof Transform ? Integer.MIN_VALUE : updateOrderOf(o.getClass()))
            .thenComparing(o -> o.getClass().getSimpleName());

    public HashMap<Class<?>, ComponentStore<?>> getStores() {
        return stores;
    }

    /** Takes over entities created before any scene existed (EntitySceneManager's staging area). */
    public void mergeTemporaryStore(int entities, HashMap<Class<?>, ComponentStore<?>> componentStore) {
        this.stores = new HashMap<>(componentStore);
        for (int id = next_entity; id < entities; id++) {
            if (info(id) == null) record(id);
        }
        this.next_entity = Math.max(next_entity, entities);
    }

    /** Copies name, active and tags from another entity's record (used by duplicate/paste). */
    public void copyEntityInfo(EntityInfo from, int to) {
        EntityInfo target = info(to);
        if (from != null && target != null) target.copyFrom(from);
    }

    public <T extends Camera> void setCamera(T camera) {
        this.camera = camera;
    }

    public Camera getCamera() {
        return camera;
    }
}
