package redegs.editor.inspector;

import redegs.engine.engine.system.component.Component;

import java.util.HashMap;
import java.util.Map;

/**
 * Maps component classes to their inspectors. Lookup walks up the class hierarchy, so a subclass
 * without its own inspector uses its parent's; anything else gets {@link GenericInspector}.
 */
public final class InspectorRegistry {
    private final Map<Class<?>, ComponentInspector<?>> inspectors = new HashMap<>();
    private final Map<Class<?>, ComponentInspector<?>> resolved = new HashMap<>();
    private final GenericInspector fallback = new GenericInspector();

    public InspectorRegistry() {
        register(new TransformInspector());
        register(new CameraInspector());
        register(new ControllableCameraInspector());
        register(new LightSourceInspector());
        register(new PointLightInspector());
        register(new AreaLightInspector());
        register(new DirectionalLightInspector());
        register(new ModelInspector());
        register(new BillboardInspector());
        register(new BoundingBoxInspector());
        register(new CubemapInspector());
        register(new TextureInspector());
        register(new ScriptInspector());
        register(new ColliderInspector());
        register(new RigidBodyInspector());
        register(new CharacterControllerInspector());
        register(new ProceduralMeshInspector());
    }

    public void register(ComponentInspector<?> inspector) {
        inspectors.put(inspector.type(), inspector);
        resolved.clear();
    }

    public ComponentInspector<?> find(Component component) {
        return resolved.computeIfAbsent(component.getClass(), this::lookup);
    }

    private ComponentInspector<?> lookup(Class<?> type) {
        for (Class<?> c = type; c != null && c != Object.class; c = c.getSuperclass()) {
            ComponentInspector<?> inspector = inspectors.get(c);
            if (inspector != null) return inspector;
        }
        return fallback;
    }
}
