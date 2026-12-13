package redegs.engine.graphics;

import redegs.engine.engine.system.project.Project;
import com.google.gson.JsonObject;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.EXTTextureSRGBDecode;
import org.lwjgl.opengl.GL;
import org.w3c.dom.Text;
import redegs.engine.engine.system.EntitySceneManager;
import redegs.engine.engine.system.asset.AssetManager;
import redegs.engine.engine.system.component.Component;
import redegs.engine.engine.system.component.ComponentMeta;
import redegs.engine.engine.system.component.ComponentRegistry;

import javax.imageio.ImageIO;
import javax.swing.text.html.parser.Entity;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.Base64;

import static org.lwjgl.opengl.GL11C.*;
import static org.lwjgl.opengl.GL13C.*;
import static org.lwjgl.opengl.GL14.GL_DEPTH_COMPONENT24;
import static org.lwjgl.opengl.GL21C.GL_SRGB;
import static org.lwjgl.opengl.GL21C.GL_SRGB_ALPHA;
import static org.lwjgl.opengl.GL21C.GL_SRGB8_ALPHA8;
import static org.lwjgl.opengl.GL12C.GL_CLAMP_TO_EDGE;
import static org.lwjgl.opengl.GL30C.GL_RGBA16F;
import static org.lwjgl.opengl.GL30C.GL_RGBA32F;
import static org.lwjgl.opengl.GL30C.glGenerateMipmap;

@ComponentMeta(name = "Texture", category = "Assets", description = "A texture asset or generated texture.")
public class Texture extends Component {
    public enum AttachmentType {
        COLOR,
        DEPTH,
        POSITION,
        NORMALS,
        /** Final image stored sRGB-encoded; sampled without decoding so UI shows it as the window would. */
        SRGB_COLOR,
        /** Linear HDR colour (RGBA16F): the lit scene before tone mapping. Linear filtering, clamped edges. */
        HDR_COLOR,
        /** Linear HDR colour without alpha (R11F_G11F_B10F, half the memory): bloom mip chain. */
        HDR_RGB,
        /** 8-bit colour with linear filtering and clamped edges (holds the tone-mapped, gamma-encoded image). */
        LDR_COLOR,
    }

    public enum TextureType {
        IMAGE,
        ATTACHMENT,
        CUBEMAP
    }

    private transient int id;
    private int width, height;

    private transient Image image = null;
    private AttachmentType attachment_type = null;
    private TextureType texture_type = null;
    private Cubemap.Face face;
    protected String location;
    private String generatedKind = null;
    private int minFilter = GL_LINEAR_MIPMAP_LINEAR;
    private int magFilter = GL_LINEAR;
    private int wrapS = GL_REPEAT;
    private int wrapT = GL_REPEAT;

    private boolean setup = false;
    /** Stored as plain RGB data instead of sRGB colour (normal maps and other non-colour data). */
    private boolean linear = false;
    /** Generated at load time from a greyscale height map at {@link #location} (see {@link #normalMapFromHeight}). */
    private boolean fromHeight = false;
    /** How strongly height differences bend the generated normals. */
    public static final float HEIGHT_TO_NORMAL_STRENGTH = 2.0f;

    private static Texture defaultTexure;

    public Texture(String path_to_texture, Cubemap.Face face, int entity) {
        super(entity);
        name = "TextureComponent";

        id = glGenTextures();
        texture_type = TextureType.CUBEMAP;
        attachment_type = null;
        this.face = face;

        fromFile(path_to_texture, TextureType.CUBEMAP, face);
        setup = true;
    }
    public Texture(String path_to_texture, int entity) {
        this(path_to_texture, entity, false);
    }

    /** @param linear true for data textures such as normal maps, which must not be sRGB-decoded when sampled. */
    public Texture(String path_to_texture, int entity, boolean linear) {
        super(entity);
        name = "TextureComponent";

        id = glGenTextures();
        texture_type = TextureType.IMAGE;
        attachment_type = null;
        this.linear = linear;

        fromFile(path_to_texture);

        setup = true;
    }

    public boolean isLinear() {
        return linear;
    }

    /**
     * Asset-manager key for a texture loaded from {@code location}. The colour, linear and generated-from-height
     * versions of one file are different textures, so each gets its own key.
     */
    public static String cacheKey(String location, boolean linear, boolean fromHeight) {
        String k = Image.key(location);
        return fromHeight ? k + Image.NORMAL_FROM_HEIGHT : linear ? k + "#linear" : k;
    }

    /** The texture for the image file at {@code path}, shared with every other user of the same file. */
    public static Texture load(String path, int entity, boolean linear) {
        Texture cached = AssetManager.get(Texture.class, cacheKey(path, linear, false));
        return cached != null ? cached : new Texture(path, entity, linear);
    }

    /**
     * This image as a linear (non-sRGB) texture, for use as a normal map. Returns this texture if it already is
     * linear or was not loaded from a file; otherwise loads (or reuses) a linear copy of the same file.
     */
    public Texture asLinear() {
        if (linear || location == null || texture_type != TextureType.IMAGE) return this;
        return load(location, entity, true);
    }

    /**
     * This image prepared for use as a normal map: a greyscale image is treated as a height map and converted,
     * anything else is used as a (linear) normal map directly.
     */
    public Texture asNormalMap() {
        if (fromHeight || linear || location == null || texture_type != TextureType.IMAGE) return this;
        return TextureCache.isHeightMap(location) ? normalMapFromHeight(location, entity) : asLinear();
    }

    public boolean isFromHeight() {
        return fromHeight;
    }

    /** A normal map generated from the greyscale height map at {@code path} (reused if already generated). */
    public static Texture normalMapFromHeight(String path, int entity) {
        Texture cached = AssetManager.get(Texture.class, cacheKey(path, true, true));
        if (cached != null) return cached;
        Texture t = new Texture(entity);
        t.loadNormalFromHeight(path);
        return t;
    }

    private void loadNormalFromHeight(String path) {
        location = path;
        linear = true;
        fromHeight = true;
        if (uploadBaked(path)) {
            AssetManager.register(cacheKey(path, true, true), this);
            return;
        }
        // Usually generated in parallel by Image.prefetch during the load; otherwise generate it now.
        Image normalMap = Image.getCached(Image.key(path) + Image.NORMAL_FROM_HEIGHT);
        if (normalMap == null) normalMap = Image.heightToNormal(Image.load(path), HEIGHT_TO_NORMAL_STRENGTH);

        bind();
        glPixelStorei(GL_UNPACK_ALIGNMENT, 1);
        glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA8, normalMap.getWidth(), normalMap.getHeight(),
                0, GL_RGBA, GL_UNSIGNED_BYTE, normalMap.getByteBuffer());
        glGenerateMipmap(GL_TEXTURE_2D);
        applyTextureParameters();
        unbind();

        width = normalMap.getWidth();
        height = normalMap.getHeight();
        setup = true;
        image = null; // regenerated from the file on load, so the pixels needn't be kept
        AssetManager.register(cacheKey(path, true, true), this);
    }

    public Texture(int entity) {
        super(entity);
        name = "TextureComponent";

        id = glGenTextures();
        texture_type = TextureType.IMAGE;
        attachment_type = null;

        setup = false;


    }

    static {
        ComponentRegistry.register(
                Texture.class,
                Texture::empty
        );
    }
    public Texture(int width, int height, AttachmentType attachment_type, int entity) {
        super(entity);
        name = "TextureComponent";

        this.attachment_type = attachment_type;
        createAttachment(width, height);
        setup = true;
    }
    public Texture(String path_to_texture, Cubemap.Face face) {
        super(-1);
        name = "TextureComponent";

        id = glGenTextures();
        texture_type = TextureType.CUBEMAP;
        attachment_type = null;
        this.face = face;

        fromFile(path_to_texture, TextureType.CUBEMAP, face);
        setup = true;
    }
    public Texture(String path_to_texture) {
        super(-1);
        name = "TextureComponent";

        id = glGenTextures();
        texture_type = TextureType.IMAGE;
        attachment_type = null;

        fromFile(path_to_texture);

        setup = true;
    }
    public Texture(int width, int height, AttachmentType attachment_type) {
        super(-1);
        name = "TextureComponent";

        this.attachment_type = attachment_type;
        createAttachment(width, height);
        setup = true;
    }
    public Texture(Cubemap.Face face, int entity) {
        super(entity);
        name = "TextureComponent";

        id = glGenTextures();
        texture_type = TextureType.CUBEMAP;
        attachment_type = null;
        this.face = face;

        setup = false;
    }

    @Override
    public JsonObject Save() {
        super.Save();
        JsonObject o = new JsonObject();
        if (location != null) {
            o.addProperty("location", Project.toStored(location));
        }
        if (generatedKind != null) {
            o.addProperty("generated", generatedKind);
        }

        if (attachment_type != null) {
            o.addProperty("attachment_type", attachment_type.ordinal());
        }
        if (texture_type != null) {
            o.addProperty("texture_type", texture_type.ordinal());
        }
        if (face != null) {
            o.addProperty("face", face.ordinal());
        }
        if (linear) {
            o.addProperty("linear", true);
        }
        if (fromHeight) {
            o.addProperty("fromHeight", true);
        }
        o.addProperty("minFilter", minFilter);
        o.addProperty("magFilter", magFilter);
        o.addProperty("wrapS", wrapS);
        o.addProperty("wrapT", wrapT);

        try {
            if (location == null && generatedKind == null && image != null)
                o.addProperty("data", Base64.getEncoder().encodeToString(image.toBytes()));
        } catch (Exception e) {
            System.err.println("(Texture) Could not embed generated image data in the save: " + e);
        }

        return o;
    }

    @Override
    public void Load(JsonObject data) {
        super.Load(data);
        String l = null;
        if ( data.get("location") != null) {
            l = Project.resolve(data.get("location").getAsString());

        }
        if (data.get("generated") != null) {
            generatedKind = data.get("generated").getAsString();
        }

        if (data.get("attachment_type") != null) {
            attachment_type = AttachmentType.values()[data.get("attachment_type").getAsInt()];
        }
        if (data.get("texture_type") != null) {
            texture_type = TextureType.values()[data.get("texture_type").getAsInt()];
        }
        if (data.get("face") != null) {
            face = Cubemap.Face.values()[data.get("face").getAsInt()];
        }
        if (data.get("linear") != null) {
            linear = data.get("linear").getAsBoolean();
        }
        if (data.get("fromHeight") != null) {
            fromHeight = data.get("fromHeight").getAsBoolean();
        }
        if (data.get("minFilter") != null) {
            minFilter = data.get("minFilter").getAsInt();
        }
        if (data.get("magFilter") != null) {
            magFilter = data.get("magFilter").getAsInt();
        }
        if (data.get("wrapS") != null) {
            wrapS = data.get("wrapS").getAsInt();
        }
        if (data.get("wrapT") != null) {
            wrapT = data.get("wrapT").getAsInt();
        }


        if (l != null) {
            location = l;
            try {
                if (texture_type == TextureType.CUBEMAP) {
                    fromFile(l, TextureType.CUBEMAP, face);
                } else if (fromHeight) {
                    loadNormalFromHeight(l);
                } else {
                    fromFile(l);
                }
            } catch (RuntimeException e) {
                // A moved/deleted file shouldn't abort loading the whole scene: show magenta and keep the path.
                System.err.println("(Texture.java) Could not load texture '" + l + "': " + e.getMessage());
                TextureType savedType = texture_type;
                createSolidColor(255, 0, 255, 255);
                texture_type = savedType;
                location = l;
            }
        } else if ("black".equals(generatedKind)) {
            createSolidColor(0, 0, 0, 255);
        } else if ("white".equals(generatedKind)) {
            createSolidColor(255, 255, 255, 255);
        } else if ("empty".equals(generatedKind)) {
            setup = false;
        } else {
            String raw = data.get("data") != null ? data.get("data").getAsString() : null;
            if (raw != null && !raw.isBlank()) {
                byte[] bytes = Base64.getDecoder().decode(raw);
                fromBytes(bytes, texture_type, face);
            }
        }
    }

    public static Texture fromJson(JsonObject data, int entity) {
        // Image files are shared assets: reuse the texture if this file is already loaded (in the same form).
        Texture cached = loadedTextureFor(data);
        if (cached != null) return cached;
        Texture t = new Texture(entity);
        t.Load(data);
        return  t;
    }

    private static Texture loadedTextureFor(JsonObject data) {
        if (data.get("location") == null || data.get("location").isJsonNull()) return null;
        if (data.get("texture_type") != null && data.get("texture_type").getAsInt() != TextureType.IMAGE.ordinal()) return null;
        String l = Project.resolve(data.get("location").getAsString());
        boolean lin = data.get("linear") != null && data.get("linear").getAsBoolean();
        boolean fh = data.get("fromHeight") != null && data.get("fromHeight").getAsBoolean();
        return AssetManager.get(Texture.class, cacheKey(l, lin, fh));
    }

    /** Locations of the image files a saved texture needs (empty for generated or cube map textures). */
    public static void collectImagePaths(JsonObject data, java.util.Collection<String> images, java.util.Collection<String> heightMaps) {
        if (data == null || data.get("location") == null || data.get("location").isJsonNull()) return;
        if (data.get("texture_type") != null && data.get("texture_type").getAsInt() != TextureType.IMAGE.ordinal()) return;
        String l = Project.resolve(data.get("location").getAsString());
        boolean lin = data.get("linear") != null && data.get("linear").getAsBoolean();
        boolean fh = data.get("fromHeight") != null && data.get("fromHeight").getAsBoolean();
        if (AssetManager.get(Texture.class, cacheKey(l, lin, fh)) != null) return;
        (fh ? heightMaps : images).add(l);
    }

    public void bind() {
        glBindTexture(GL_TEXTURE_2D, id);
    }
    public void unbind() { glBindTexture(GL_TEXTURE_2D, 0);}

    public void use(int texureUnit) {
        glActiveTexture(GL_TEXTURE0+texureUnit);
        glBindTexture(GL_TEXTURE_2D, id);
    }
    public void use(int texureUnit, Shader shader, String name) {
        glActiveTexture(GL_TEXTURE0+texureUnit);
        glBindTexture(GL_TEXTURE_2D, id);
        shader.setUniform1i(name, texureUnit);
    }

    public void resize(int width, int height) {
        ;
    }

    private void fromFile(String path_to_texture) {
        fromFile(path_to_texture, TextureType.IMAGE, null);
    }

    /** Uploads the baked (compressed, mipmapped) version from {@link TextureCache} if there is one. */
    private boolean uploadBaked(String path) {
        TextureCache.Baked baked = TextureCache.take(path, linear, fromHeight);
        if (baked == null) return false;
        try {
            bind();
            baked.upload();
            applyTextureParameters();
            unbind();
            width = baked.width;
            height = baked.height;
            compressed = true;
            setup = true;
            image = null;
            return true;
        } finally {
            baked.free();
        }
    }

    /** Uploaded from a baked, block-compressed cache file. */
    private boolean compressed;

    public boolean isCompressed() {
        return compressed;
    }

    private void fromFile(String path_to_texture, TextureType type, Cubemap.Face face) {
        location = path_to_texture;
        if (this.setup) {
            System.err.println("Cannot load texture from file on already existing texture.");
        };
        if (type == TextureType.IMAGE && uploadBaked(path_to_texture)) {
            AssetManager.register(cacheKey(location, linear, false), this);
            return;
        }

        image = Image.load(path_to_texture); // decoded in parallel by Image.prefetch when part of a bigger load
        ByteBuffer bytes = image.getByteBuffer();

        glBindTexture(GL_TEXTURE_2D, id);
        glPixelStorei(GL_UNPACK_ALIGNMENT, 1);
        if (type == TextureType.IMAGE) {
            glTexImage2D(GL_TEXTURE_2D, 0, linear ? GL_RGBA8 : GL_SRGB_ALPHA, image.getWidth(), image.getHeight(), 0, GL_RGBA, GL_UNSIGNED_BYTE, bytes);
            glGenerateMipmap(GL_TEXTURE_2D);
            applyTextureParameters();
        } else if (type == TextureType.CUBEMAP) {
            if (face == null) throw new RuntimeException("Must give face index for this type.");
            // A face texture is only a 2D preview of the image; Cubemap.setTexture() uploads the pixels into the
            // cube map itself (this texture's id is a 2D texture, so uploading to a cube face target here was invalid).
            glTexImage2D(GL_TEXTURE_2D, 0, GL_SRGB_ALPHA, image.getWidth(), image.getHeight(), 0, GL_RGBA, GL_UNSIGNED_BYTE, bytes);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR);

        } else {
            throw new RuntimeException("Cannot load texture fromFile of this type.");
        }

        this.width = image.getWidth();
        this.height = image.getHeight();
        unbind();

        if (type == TextureType.IMAGE && location != null) {
            // The pixels are on the GPU and the file can be read again, so don't keep a second copy in memory.
            // (Cube map faces keep theirs: Cubemap uploads them from the image later.)
            image = null;
            AssetManager.register(cacheKey(location, linear, false), this);
        }
    }

    private void fromBytes(byte[] bytes, TextureType type, Cubemap.Face face) {
        if (this.setup) {
            System.err.println("Cannot load texture from file on already existing texture.");
        };

        image = new Image(bytes);
        ByteBuffer bb = image.getByteBuffer();

        glBindTexture(GL_TEXTURE_2D, id);
        glPixelStorei(GL_UNPACK_ALIGNMENT, 1);
        if (type == TextureType.IMAGE) {
            glTexImage2D(GL_TEXTURE_2D, 0, linear ? GL_RGBA8 : GL_SRGB_ALPHA, image.getWidth(), image.getHeight(), 0, GL_RGBA, GL_UNSIGNED_BYTE, bb);
            glGenerateMipmap(GL_TEXTURE_2D);
            applyTextureParameters();
        } else if (type == TextureType.CUBEMAP) {
            if (face == null) throw new RuntimeException("Must give face index for this type.");
            // A face texture is only a 2D preview of the image; Cubemap.setTexture() uploads the pixels into the
            // cube map itself (this texture's id is a 2D texture, so uploading to a cube face target here was invalid).
            glTexImage2D(GL_TEXTURE_2D, 0, GL_SRGB_ALPHA, image.getWidth(), image.getHeight(), 0, GL_RGBA, GL_UNSIGNED_BYTE, bb);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR);

        } else {
            throw new RuntimeException("Cannot load texture fromFile of this type.");
        }

        this.width = image.getWidth();
        this.height = image.getHeight();
        unbind();
    }

    private void createAttachment(int width, int height) {
        if (this.setup) {
            System.err.println("Cannot create attachment on existing texture");
            return;
        }

        this.id = glGenTextures();
        this.width = width;
        this.height = height;

        glBindTexture(GL_TEXTURE_2D, id);

        if (this.attachment_type == AttachmentType.DEPTH) {
            glTexImage2D(GL_TEXTURE_2D, 0, GL_DEPTH_COMPONENT24,
                    width, height, 0, GL_DEPTH_COMPONENT, GL_FLOAT, (ByteBuffer) null);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_NEAREST);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_NEAREST);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_BORDER);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_BORDER);
            float[] border = {1.0f, 1.0f, 1.0f, 1.0f};
            glTexParameterfv(GL_TEXTURE_2D, GL_TEXTURE_BORDER_COLOR, border);
        } else if (this.attachment_type == AttachmentType.POSITION || this.attachment_type == AttachmentType.NORMALS) {
            // World-space positions need 32-bit floats: at |x| >= 16, half floats only resolve 1.5 cm,
            // which shows up as banding in specular highlights. Normals are fine at 16 bits.
            glTexImage2D(
                    GL_TEXTURE_2D,
                    0,
                    this.attachment_type == AttachmentType.POSITION ? GL_RGBA32F : GL_RGBA16F,
                    width,
                    height,
                    0,
                    GL_RGBA,         // Format (how you provide the data - even if null)
                    GL_FLOAT,        // Type (data type of each component)
                    (ByteBuffer) null
            );
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_NEAREST);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_NEAREST);
        }
        else if (this.attachment_type == AttachmentType.SRGB_COLOR) {
            glTexImage2D(GL_TEXTURE_2D, 0, GL_SRGB8_ALPHA8, width, height, 0, GL_RGBA, GL_UNSIGNED_BYTE, (ByteBuffer) null);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
            if (GL.getCapabilities().GL_EXT_texture_sRGB_decode) {
                glTexParameteri(GL_TEXTURE_2D, EXTTextureSRGBDecode.GL_TEXTURE_SRGB_DECODE_EXT, EXTTextureSRGBDecode.GL_SKIP_DECODE_EXT);
            }
        }
        else if (this.attachment_type == AttachmentType.HDR_COLOR || this.attachment_type == AttachmentType.HDR_RGB
                || this.attachment_type == AttachmentType.LDR_COLOR) {
            if (this.attachment_type == AttachmentType.HDR_COLOR) {
                glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA16F, width, height, 0, GL_RGBA, GL_FLOAT, (ByteBuffer) null);
            } else if (this.attachment_type == AttachmentType.HDR_RGB) {
                glTexImage2D(GL_TEXTURE_2D, 0, org.lwjgl.opengl.GL30C.GL_R11F_G11F_B10F, width, height, 0, GL_RGB, GL_FLOAT, (ByteBuffer) null);
            } else {
                glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA8, width, height, 0, GL_RGBA, GL_UNSIGNED_BYTE, (ByteBuffer) null);
            }
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
        }
        else { // COLOR type
            glTexImage2D(
                    GL_TEXTURE_2D,
                    0,
                    GL_RGBA8,        // Internal format
                    width,
                    height,
                    0,
                    GL_RGBA,         // Format
                    GL_UNSIGNED_BYTE, // Type
                    (ByteBuffer) null
            );
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR);
        }
    }



    public void setNearestFiltering() {
        minFilter = GL_NEAREST;
        magFilter = GL_NEAREST;
        applyTextureParameters();
    }

    private void createSolidColor(int r, int g, int b, int a) {
        texture_type = TextureType.IMAGE;
        attachment_type = null;
        location = null;

        ByteBuffer pixel = BufferUtils.createByteBuffer(4);
        pixel.put((byte) r);
        pixel.put((byte) g);
        pixel.put((byte) b);
        pixel.put((byte) a);
        pixel.flip();

        bind();
        glPixelStorei(GL_UNPACK_ALIGNMENT, 1);
        glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA8, 1, 1, 0, GL_RGBA, GL_UNSIGNED_BYTE, pixel);
        applyTextureParameters();
        unbind();

        width = 1;
        height = 1;
        setup = true;
    }

    public void setLinearFiltering() {
        minFilter = GL_LINEAR_MIPMAP_LINEAR;
        magFilter = GL_LINEAR;
        applyTextureParameters();
    }

    public void setRepeatWrapping() {
        wrapS = GL_REPEAT;
        wrapT = GL_REPEAT;
        applyTextureParameters();
    }

    public void setClampWrapping() {
        wrapS = GL_CLAMP_TO_EDGE;
        wrapT = GL_CLAMP_TO_EDGE;
        applyTextureParameters();
    }

    private void applyTextureParameters() {
        bind();
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, minFilter);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, magFilter);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, wrapS);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, wrapT);
        unbind();
    }



    public int getId() {
        return this.id;
    }

    public AttachmentType getAttachmentType() {
        return attachment_type;
    }
    public TextureType getTextureType() {
        return texture_type;
    }
    public Cubemap.Face getFace() {
        return face;
    }
    public String getLocation() {return location; }

    public Image getImage() { return image; }

    /** Drops the decoded pixels if they can be re-read from the file (saves store the path, not the pixels). */
    public void releaseImageIfReloadable() {
        if (location != null && !location.isBlank()) image = null;
    }

    public String getAssetKey() {
        if (location != null && !location.isBlank()) {
            return cacheKey(location, linear, fromHeight);
        }
        if (generatedKind != null && !generatedKind.isBlank()) {
            return generatedKind + "Texture";
        }

        return getDisplayName();
    }

    public String getDisplayName() {
        if (generatedKind != null && !generatedKind.isBlank()) {
            return generatedKind + "Texture";
        }
        if (location == null || location.isBlank()) {
            return "Texture " + id;
        }

        try {
            return java.nio.file.Path.of(location).getFileName().toString();
        } catch (Exception e) {
            return location;
        }
    }

    public int getWidth() {
        return width;
    }

    public int getHeight() {
        return height;
    }

    /** Frees the GPU texture. The object must not be used afterwards. */
    public void destroy() {
        if (id != 0) {
            glDeleteTextures(id);
            id = 0;
        }
    }

    public String getDisplayLocation() {
        return location == null || location.isBlank() ? "(generated)" : location;
    }


    /** Engine fallback texture. Loaded from disk when running from the project, otherwise from the classpath. */
    /** Engine resource (classpath); not part of any project. */
    public static final String DEFAULT_TEXTURE_PATH = "textures/engine/defaultTexture.png";

    public static Texture defaultTexture(int entity) {
        try {
            return new Texture(DEFAULT_TEXTURE_PATH, entity);
        } catch (RuntimeException e) {
            System.err.println("(Texture.java) Default texture missing, using plain white: " + e.getMessage());
            Texture t = new Texture(entity);
            t.generatedKind = "white";
            t.createSolidColor(255, 255, 255, 255);
            return t;
        }
    }

    public static Texture defaultTexture() {
        if (defaultTexure == null) {
            try {
                defaultTexure = new Texture(DEFAULT_TEXTURE_PATH);
            } catch (RuntimeException e) {
                System.err.println("(Texture.java) Default texture missing, using plain white: " + e.getMessage());
                defaultTexure = new Texture(-1);
                defaultTexure.generatedKind = "white";
                defaultTexure.createSolidColor(255, 255, 255, 255);
            }
            defaultTexure.setNearestFiltering();
        }
        return defaultTexure;
    }

    private static Texture flatSpecular;

    /** Specular strength used when a material has no specular map (1x1, 50% grey). */
    public static final int DEFAULT_SPECULAR_STRENGTH = 128;

    /**
     * Bound as material.specular when a material has no specular map. A flat value rather than the
     * checker default texture, whose pattern would otherwise show up in every highlight.
     */
    public static Texture flatSpecular() {
        if (flatSpecular == null) {
            int v = DEFAULT_SPECULAR_STRENGTH;
            flatSpecular = new Texture(-1);
            flatSpecular.createSolidColor(v, v, v, 255);
        }
        return flatSpecular;
    }

    private static Texture flatNormal;

    /**
     * Bound as material.normal when a material has no normal map: RGB (128, 128, 255) unpacks to the
     * tangent-space direction (0, 0, 1), i.e. "use the mesh normal unchanged".
     */
    public static Texture flatNormal() {
        if (flatNormal == null) {
            flatNormal = new Texture(-1);
            flatNormal.createSolidColor(128, 128, 255, 255);
        }
        return flatNormal;
    }

    private static final java.util.Map<Integer, Texture> SOLID = new java.util.HashMap<>();

    /** A shared 1x1 texture of one colour (0..255 per channel), for shader parameter defaults. GL thread. */
    public static Texture solid(int r, int g, int b, int a) {
        int key = (r & 255) << 24 | (g & 255) << 16 | (b & 255) << 8 | (a & 255);
        return SOLID.computeIfAbsent(key, k -> {
            Texture t = new Texture(-1);
            t.createSolidColor(r, g, b, a);
            return t;
        });
    }

    public static Texture empty(int entity) {
        Texture texture = new Texture(entity);
        texture.generatedKind = "empty";
        AssetManager.register("emptyTexture", texture);
        return texture;
    }

    public static Texture black(int entity) {
        Texture texture = new Texture(entity);
        texture.generatedKind = "black";
        texture.createSolidColor(0, 0, 0, 255);
        AssetManager.register("blackTexture", texture);
        return texture;
    }

    public static Texture blackTexture(int entity) {
        return black(entity);
    }

    public static Texture empty() {
        return empty(-1);
    }

    public static Texture black() {
        return black(-1);
    }
}
