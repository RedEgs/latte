package redegs.editor.inspector;

import redegs.editor.EditorContext;
import redegs.editor.Widgets;
import redegs.engine.graphics.Texture;

public class TextureInspector extends ComponentInspector<Texture> {
    public TextureInspector() {
        super(Texture.class);
    }

    @Override
    protected void inspect(Texture t, EditorContext ctx) {
        Widgets.textureDetails(t);
    }
}
