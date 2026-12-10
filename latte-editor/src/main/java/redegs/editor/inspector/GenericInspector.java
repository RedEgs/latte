package redegs.editor.inspector;

import imgui.ImGui;
import imgui.type.ImString;
import org.joml.Vector3f;
import redegs.editor.EditorContext;
import redegs.editor.Widgets;
import redegs.engine.engine.system.component.Component;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;

/**
 * Fallback for components without a dedicated inspector: edits their public float/int/boolean/
 * String/Vector3f fields by reflection, so new components are usable in the editor straight away.
 */
public class GenericInspector extends ComponentInspector<Component> {
    public GenericInspector() {
        super(Component.class);
    }

    @Override
    protected void inspect(Component c, EditorContext ctx) {
        boolean any = false;
        for (Field f : c.getClass().getFields()) {
            int mod = f.getModifiers();
            if (Modifier.isStatic(mod) || Modifier.isFinal(mod)) continue;
            try {
                any |= drawField(c, f);
            } catch (IllegalAccessException ignored) {
            }
        }
        if (!any) ImGui.textDisabled("No editable properties.");
    }

    private boolean drawField(Component c, Field f) throws IllegalAccessException {
        Class<?> t = f.getType();
        String label = f.getName();
        Object value = f.get(c);

        if (t == float.class || t == Float.class) {
            float[] v = {value == null ? 0f : (Float) value};
            if (ImGui.dragFloat(label, v, 0.05f)) f.set(c, v[0]);
        } else if (t == int.class || t == Integer.class) {
            int[] v = {value == null ? 0 : (Integer) value};
            if (ImGui.dragInt(label, v)) f.set(c, v[0]);
        } else if (t == boolean.class || t == Boolean.class) {
            if (ImGui.checkbox(label, value != null && (Boolean) value)) f.set(c, !(value != null && (Boolean) value));
        } else if (t == String.class) {
            ImString s = new ImString(value == null ? "" : (String) value, 256);
            if (ImGui.inputText(label, s)) f.set(c, s.get());
        } else if (t == Vector3f.class && value != null) {
            Widgets.dragVec3(label, (Vector3f) value, 0.05f);
        } else {
            return false;
        }
        return true;
    }
}
