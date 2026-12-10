package redegs.editor.inspector;

import redegs.editor.EditorContext;
import redegs.engine.engine.system.component.Component;

/**
 * Draws the editor UI for one component type. Lives in the editor so components stay free of UI code.
 * Register new ones in {@link InspectorRegistry}.
 */
public abstract class ComponentInspector<T extends Component> {
    private final Class<T> type;

    protected ComponentInspector(Class<T> type) {
        this.type = type;
    }

    public Class<T> type() {
        return type;
    }

    /** Called when the entity owning the component becomes selected. */
    protected void onSelect(T component, EditorContext ctx) {}

    /** Called when the entity owning the component stops being selected (or the component is removed). */
    protected void onDeselect(T component, EditorContext ctx) {}

    /** Draws the component's properties inside the inspector panel. */
    protected abstract void inspect(T component, EditorContext ctx);

    public final void select(Component c, EditorContext ctx) {
        onSelect(type.cast(c), ctx);
    }

    public final void deselect(Component c, EditorContext ctx) {
        onDeselect(type.cast(c), ctx);
    }

    public final void draw(Component c, EditorContext ctx) {
        inspect(type.cast(c), ctx);
    }
}
