package redegs.engine.graphics;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.BufferedInputStream;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

public class Image {
    private ByteBuffer imageBuffer;
    public transient BufferedImage bufferedImage;
    private int width, height;

    static {
        // ImageIO otherwise buffers every stream through a temp file on disk.
        ImageIO.setUseCache(false);
    }

    // ---- Decode cache: lets a load decode all its images in parallel up front, and decode each file only once ----

    private static final java.util.concurrent.ConcurrentHashMap<String, Image> cache = new java.util.concurrent.ConcurrentHashMap<>();
    /** Suffix of the cache entry holding the normal map generated from a height map. */
    public static final String NORMAL_FROM_HEIGHT = "#normalFromHeight";

    /** Canonical form of a path for caching: absolute and normalized if it's a file on disk, unchanged otherwise. */
    public static String key(String path) {
        if (path == null) return null;
        try {
            File f = new File(path);
            if (redegs.engine.engine.system.asset.FileStatCache.isFile(f)) return f.toPath().toAbsolutePath().normalize().toString();
        } catch (RuntimeException ignored) {
        }
        return path;
    }

    /** The decoded image at {@code path}, decoding it only if no load has decoded it yet. */
    public static Image load(String path) {
        String k = key(path);
        Image img = cache.get(k);
        if (img == null) {
            img = new Image(path);
            cache.put(k, img);
        }
        return img;
    }

    public static Image getCached(String key) {
        return cache.get(key);
    }

    /**
     * Decodes images on all cores ahead of time. {@code heightMaps} are also checked for being greyscale and,
     * if so, converted to normal maps (cached under key + {@link #NORMAL_FROM_HEIGHT}).
     */
    public static void prefetch(java.util.Collection<String> images, java.util.Collection<String> heightMaps, float normalStrength) {
        java.util.Set<String> heights = new java.util.HashSet<>(heightMaps);
        java.util.Set<String> all = new java.util.LinkedHashSet<>(images);
        all.addAll(heights);
        all.parallelStream().forEach(path -> {
            try {
                Image img = load(path);
                if (heights.contains(path) && isGreyscale(img)) {
                    cache.computeIfAbsent(key(path) + NORMAL_FROM_HEIGHT, k -> heightToNormal(img, normalStrength));
                }
            } catch (RuntimeException e) {
                // Reported when the texture itself is created.
            }
        });
    }

    /**
     * For loader threads: decodes a "bump" texture and, if it is greyscale (a height map), also the normal map
     * made from it. Returns true if it was a height map.
     */
    public static boolean prepareBumpMap(String path, float normalStrength) {
        Image img = load(path);
        if (!isGreyscale(img)) return false;
        cache.computeIfAbsent(key(path) + NORMAL_FROM_HEIGHT, k -> heightToNormal(img, normalStrength));
        return true;
    }

    /** Drops all decoded images (they're only needed until uploaded to the GPU). */
    public static void clearCache() {
        cache.clear();
    }

    /** True if a sample of the pixels all have r == g == b (allowing for compression noise). */
    public static boolean isGreyscale(Image img) {
        ByteBuffer px = img.getByteBuffer();
        int w = img.getWidth(), h = img.getHeight();
        for (int y = 0; y < 16; y++) {
            for (int x = 0; x < 16; x++) {
                int i = ((y * h / 16) * w + (x * w / 16)) * 4;
                int r = px.get(i) & 255, g = px.get(i + 1) & 255, b = px.get(i + 2) & 255;
                if (Math.abs(r - g) > 8 || Math.abs(g - b) > 8) return false;
            }
        }
        return true;
    }

    /**
     * Converts a height map to a tangent-space normal map (Sobel filter, wrapping at the edges since these
     * textures tile). Image rows run along +V, which is the bitangent direction.
     */
    public static Image heightToNormal(Image src, float strength) {
        int w = src.getWidth(), h = src.getHeight();
        ByteBuffer px = src.getByteBuffer();
        float[] hgt = new float[w * h];
        for (int i = 0; i < w * h; i++) {
            hgt[i] = ((px.get(i * 4) & 255) + (px.get(i * 4 + 1) & 255) + (px.get(i * 4 + 2) & 255)) / 765f;
        }
        byte[] out = new byte[w * h * 4];
        for (int y = 0; y < h; y++) {
            int up = ((y - 1 + h) % h) * w, row = y * w, down = ((y + 1) % h) * w;
            for (int x = 0; x < w; x++) {
                int l = (x - 1 + w) % w, r = (x + 1) % w;
                float dx = (hgt[up + r] + 2 * hgt[row + r] + hgt[down + r]) - (hgt[up + l] + 2 * hgt[row + l] + hgt[down + l]);
                float dy = (hgt[down + l] + 2 * hgt[down + x] + hgt[down + r]) - (hgt[up + l] + 2 * hgt[up + x] + hgt[up + r]);
                float nx = -dx * strength, ny = -dy * strength;
                float inv = 1f / (float) Math.sqrt(nx * nx + ny * ny + 1f);
                int o = (row + x) * 4;
                out[o]     = (byte) Math.round((nx * inv * 0.5f + 0.5f) * 255f);
                out[o + 1] = (byte) Math.round((ny * inv * 0.5f + 0.5f) * 255f);
                out[o + 2] = (byte) Math.round((inv * 0.5f + 0.5f) * 255f);
                out[o + 3] = (byte) 255;
            }
        }
        ByteBuffer buf = ByteBuffer.allocateDirect(out.length).order(ByteOrder.nativeOrder());
        buf.put(out).flip();
        return new Image(w, h, buf);
    }

    /** Raw RGBA pixels without a BufferedImage (generated images). */
    public Image(int width, int height, ByteBuffer rgba) {
        this.width = width;
        this.height = height;
        this.imageBuffer = rgba;
    }

    public int getWidth() {
        return width;
    }

    public int getHeight() {
        return height;
    }

    public Image(String path_to_image) {
        try (InputStream in = open(path_to_image)) {
            bufferedImage = ImageIO.read(in);
        } catch (IOException e) {
            throw new RuntimeException("Failed to read image: " + path_to_image, e);
        }
        if (bufferedImage == null) {
            throw new RuntimeException("Unsupported image format (ImageIO reads png, jpg, bmp, gif): " + path_to_image);
        }
        width = bufferedImage.getWidth();
        height = bufferedImage.getHeight();
        imageBuffer = convertToRGBA(bufferedImage);
    }

    /**
     * Opens an image from disk, falling back to the classpath so engine resources such as
     * "src/main/resources/textures/x.png" or "textures/x.png" still load from a jar or another working directory.
     */
    private static InputStream open(String path) throws IOException {
        if (path == null || path.isBlank()) {
            throw new FileNotFoundException("No image path given.");
        }

        File file = new File(path);
        if (file.isFile()) {
            return new BufferedInputStream(new FileInputStream(file));
        }

        String resource = path.replace('\\', '/');
        String sourcePrefix = "src/main/resources/";
        int idx = resource.indexOf(sourcePrefix);
        if (idx >= 0) resource = resource.substring(idx + sourcePrefix.length());
        if (!resource.startsWith("/")) resource = "/" + resource;

        InputStream in = Image.class.getResourceAsStream(resource);
        if (in == null) {
            throw new FileNotFoundException("Image not found on disk (" + file.getAbsolutePath() + ") or classpath (" + resource + ")");
        }
        return new BufferedInputStream(in);
    }

    public Image(byte[] bytes) {
        fromBytes(bytes);
    }

    public Image(BufferedImage image) {
        bufferedImage = image;
        width = image.getWidth();
        height = image.getHeight();
        imageBuffer = convertToRGBA(image);
    }

    public ByteBuffer getByteBuffer() {
        return imageBuffer;
    }

    public static ByteBuffer convertToRGBA(BufferedImage image) {
        int width = image.getWidth();
        int height = image.getHeight();
        byte[] out = new byte[width * height * 4];

        if (!copyRawBytes(image, out)) {
            // Any other layout (palette, 16-bit, ...): let Java convert it, in one call rather than per pixel.
            int[] pixels = image.getRGB(0, 0, width, height, null, 0, width);
            for (int i = 0, o = 0; i < pixels.length; i++, o += 4) {
                int p = pixels[i];
                out[o] = (byte) (p >> 16);
                out[o + 1] = (byte) (p >> 8);
                out[o + 2] = (byte) p;
                out[o + 3] = (byte) (p >> 24);
            }
        }

        ByteBuffer buffer = ByteBuffer.allocateDirect(out.length).order(ByteOrder.nativeOrder());
        buffer.put(out).flip();
        return buffer;
    }

    /**
     * Fast path for the layouts ImageIO produces for ordinary png/jpg files: swizzle the raw bytes straight
     * into RGBA instead of converting pixel by pixel. Returns false for anything else.
     */
    private static boolean copyRawBytes(BufferedImage image, byte[] out) {
        int type = image.getType();
        int bands;
        if (type == BufferedImage.TYPE_3BYTE_BGR) bands = 3;
        else if (type == BufferedImage.TYPE_4BYTE_ABGR) bands = 4;
        else if (type == BufferedImage.TYPE_BYTE_GRAY) bands = 1;
        else return false;

        java.awt.image.WritableRaster raster = image.getRaster();
        if (!(raster.getDataBuffer() instanceof java.awt.image.DataBufferByte db) || db.getNumBanks() != 1 || db.getOffset() != 0
                || raster.getSampleModelTranslateX() != 0 || raster.getSampleModelTranslateY() != 0
                || !(raster.getSampleModel() instanceof java.awt.image.PixelInterleavedSampleModel sm)
                || sm.getPixelStride() != bands || sm.getScanlineStride() != image.getWidth() * bands) {
            return false;
        }

        byte[] src = db.getData();
        int n = image.getWidth() * image.getHeight();
        switch (bands) {
            case 3 -> { // B, G, R
                for (int i = 0, s = 0, o = 0; i < n; i++, s += 3, o += 4) {
                    out[o] = src[s + 2]; out[o + 1] = src[s + 1]; out[o + 2] = src[s]; out[o + 3] = (byte) 255;
                }
            }
            case 4 -> { // A, B, G, R
                for (int i = 0, s = 0, o = 0; i < n; i++, s += 4, o += 4) {
                    out[o] = src[s + 3]; out[o + 1] = src[s + 2]; out[o + 2] = src[s + 1]; out[o + 3] = src[s];
                }
            }
            default -> { // grey
                for (int i = 0, o = 0; i < n; i++, o += 4) {
                    byte v = src[i];
                    out[o] = v; out[o + 1] = v; out[o + 2] = v; out[o + 3] = (byte) 255;
                }
            }
        }
        return true;
    }

    public void fromBytes(byte[] bytes) {
        try {
            InputStream is = new ByteArrayInputStream(bytes);
            bufferedImage = ImageIO.read(is);
        } catch (IOException e) {
            throw new RuntimeException("Failed to decode image bytes", e);
        }
        if (bufferedImage == null) {
            throw new RuntimeException("Image bytes are empty or in an unsupported format");
        }
        width = bufferedImage.getWidth();
        height = bufferedImage.getHeight();
        imageBuffer = convertToRGBA(bufferedImage);

    }

    public byte[] toBytes() {
        return toBytes(toBufferedImage());
    }

    /** The image as a BufferedImage (rebuilt from the pixels for generated images). */
    public BufferedImage toBufferedImage() {
        if (bufferedImage != null) return bufferedImage;
        BufferedImage img = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        for (int i = 0; i < width * height; i++) {
            int r = imageBuffer.get(i * 4) & 255, g = imageBuffer.get(i * 4 + 1) & 255;
            int b = imageBuffer.get(i * 4 + 2) & 255, a = imageBuffer.get(i * 4 + 3) & 255;
            img.setRGB(i % width, i / width, (a << 24) | (r << 16) | (g << 8) | b);
        }
        return img;
    }

    public static byte[] toBytes(Image image) {
        return toBytes(image.bufferedImage);
    }

    /**
     * Encodes as PNG: lossless, keeps alpha, and ImageIO.read still auto-detects older jpg data when loading.
     * (The jpg writer returns false and writes nothing for ARGB images, which produced empty saved textures.)
     */
    public static byte[] toBytes(BufferedImage bufferedImage) {
        try {
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            if (!ImageIO.write(bufferedImage, "png", baos)) {
                throw new IOException("No PNG writer available for image type " + bufferedImage.getType());
            }
            return baos.toByteArray();
        } catch (IOException e) {
            throw new RuntimeException("Failed to encode image", e);
        }
    }

    public static byte[] empty(int width, int height) {
        BufferedImage blankImage = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        return toBytes(blankImage);
    }
}
