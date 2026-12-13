package redegs.engine.graphics;

import org.joml.Vector2f;
import org.joml.Vector3f;
import org.lwjgl.BufferUtils;
import org.lwjgl.PointerBuffer;
import org.lwjgl.assimp.*;
import org.lwjgl.system.MemoryStack;
import redegs.engine.engine.system.asset.AssetManager;

import java.io.File;
import java.nio.IntBuffer;
import java.util.ArrayList;
import java.util.List;

import static org.lwjgl.assimp.Assimp.*;

public class ModelLoader {

    private static final int ASSIMP_FLAGS =
            aiProcess_Triangulate       |
                    aiProcess_GenSmoothNormals  |
                    aiProcess_CalcTangentSpace  |
                    aiProcess_LimitBoneWeights  |
                    aiProcess_ImproveCacheLocality |
                    aiProcess_SortByPType       |
                    aiProcess_FindDegenerates   |
                    aiProcess_FindInvalidData   |
                    aiProcess_FlipUVs;

    public static List<Mesh> load(String path, int entity) {
        return load(path, ASSIMP_FLAGS, entity);
    }

    public static List<Mesh> load(String path, int flags, int entity) {
        File file = new File(path);
        if (!file.exists()) {
            throw new RuntimeException("Model file not found: " + path);
        }

        String directory = file.getParent();
        if (directory == null) directory = ".";

        // Read ahead on a loader thread (SceneLoading)? Then only the GPU part is left to do here.
        AIScene scene = flags == ASSIMP_FLAGS ? preparsed.remove(Image.key(path)) : null;
        if (scene == null) scene = aiImportFile(path, flags);
        if (scene == null) {
            throw new RuntimeException("Failed to load model: " + aiGetErrorString());
        }

        List<Mesh> meshes = new ArrayList<>();
        try {
            prefetchTextures(scene, directory);   // a no-op for images a loader thread already decoded
            processNode(scene.mRootNode(), scene, meshes, directory, entity);
        } finally {
            releaseScene(scene);
            // While a scene is loading, other models still need the images decoded for them.
            if (!redegs.engine.engine.system.scene.SceneLoading.isBusy()) {
                Image.clearCache();
                TextureCache.clearPrepared();
            }
        }
        return meshes;
    }

    // ---- Reading ahead (loader threads) ----

    /** Models imported by {@link #preparse} and not built yet, by {@link Image#key}. */
    private static final java.util.concurrent.ConcurrentHashMap<String, AIScene> preparsed = new java.util.concurrent.ConcurrentHashMap<>();

    /** A texture file a model uses, and how: colour, linear (normal map) or a bump slot (maybe a height map). */
    public record TextureUse(String path, boolean linear, boolean bumpSlot) {}

    /**
     * The CPU part of {@link #load}, safe to run on any thread: imports the file with Assimp and keeps the
     * result for the {@code load} that follows (on the GL thread). Returns the textures it uses, so they can be
     * decoded in parallel too. Throws if the file can't be read.
     */
    public static List<TextureUse> preparse(String path) {
        File file = new File(path);
        if (!file.isFile()) throw new RuntimeException("Model file not found: " + path);
        String directory = file.getParent() == null ? "." : file.getParent();
        AIScene scene = aiImportFile(path, ASSIMP_FLAGS);
        if (scene == null) throw new RuntimeException("Failed to load model " + path + ": " + aiGetErrorString());
        // Copy the vertex and index data out now too: it's CPU work the GL thread would otherwise do.
        for (int i = 0; i < scene.mNumMeshes(); i++) {
            AIMesh m = AIMesh.create(scene.mMeshes().get(i));
            meshData.put(m.address(), extractMesh(m));
        }
        AIScene old = preparsed.put(Image.key(path), scene);
        if (old != null) releaseScene(old);

        List<TextureUse> uses = new ArrayList<>();
        for (int i = 0; i < scene.mNumMaterials(); i++) {
            AIMaterial mat = AIMaterial.create(scene.mMaterials().get(i));
            String d = texturePath(mat, aiTextureType_DIFFUSE, directory);
            if (d != null) uses.add(new TextureUse(d, false, false));
            String s = texturePath(mat, aiTextureType_SPECULAR, directory);
            if (s != null) uses.add(new TextureUse(s, false, false));
            String n = texturePath(mat, aiTextureType_NORMALS, directory);
            if (n != null) {
                uses.add(new TextureUse(n, true, false));
            } else {
                String h = texturePath(mat, aiTextureType_HEIGHT, directory);
                if (h != null) uses.add(new TextureUse(h, true, true));
            }
        }
        return uses;
    }

    /** Vertex/index data copied out of a read-ahead model's meshes, by the AIMesh's address. */
    /** {@code packed}: the vertices interleaved for glBufferData (native memory: freed by the Mesh, or here if unused). */
    private record MeshData(float[] positions, IntBuffer indices, java.nio.FloatBuffer packed) {
        void free() {
            org.lwjgl.system.MemoryUtil.memFree(packed);
        }
    }
    private static final java.util.concurrent.ConcurrentHashMap<Long, MeshData> meshData = new java.util.concurrent.ConcurrentHashMap<>();

    /** Frees models that were read ahead but never built (a cancelled or failed load). */
    public static void releasePreparsed() {
        for (String k : new ArrayList<>(preparsed.keySet())) {
            AIScene s = preparsed.remove(k);
            if (s != null) releaseScene(s);
        }
        for (Long k : new ArrayList<>(meshData.keySet())) {
            MeshData d = meshData.remove(k);
            if (d != null) d.free();
        }
    }

    /** Releases an Assimp scene and any mesh data still held for it. */
    private static void releaseScene(AIScene scene) {
        for (int i = 0; i < scene.mNumMeshes(); i++) {
            MeshData d = meshData.remove(scene.mMeshes().get(i));
            if (d != null) d.free();
        }
        aiReleaseImport(scene);
    }

    // ---- Node traversal ----

    private static void processNode(AINode node, AIScene scene, List<Mesh> meshes, String directory, int entity) {
        if (node == null) return;

        IntBuffer nodeMeshes = node.mMeshes();
        for (int i = 0; i < node.mNumMeshes(); i++) {
            AIMesh aiMesh = AIMesh.create(scene.mMeshes().get(nodeMeshes.get(i)));
            meshes.add(processMesh(aiMesh, scene, directory, entity));
        }

        PointerBuffer children = node.mChildren();
        for (int i = 0; i < node.mNumChildren(); i++) {
            processNode(AINode.create(children.get(i)), scene, meshes, directory, entity);
        }
    }

    // ---- Mesh processing ----

    private static Mesh processMesh(AIMesh aiMesh, AIScene scene, String directory, int entity) {
        // Copied out on a loader thread already (preparse)? Then only the GPU upload is left.
        MeshData pre = meshData.remove(aiMesh.address());
        MeshData data = pre != null ? pre : extractMesh(aiMesh);
        Material material = extractMaterial(aiMesh, scene, directory, entity);

        ArrayList<Material> materials = new ArrayList<>();
        materials.add(material);

        return new Mesh(data.positions(), data.indices(), materials, data.packed());
    }

    /**
     * Copies a mesh out of Assimp: vertices interleaved straight into one native buffer (the GPU layout,
     * {@link Vertex#FLOATS} floats each), positions into a plain array, and the indices. No per-vertex
     * objects are made. Missing attributes are zero (colour: white).
     */
    private static MeshData extractMesh(AIMesh aiMesh) {
        int n = aiMesh.mNumVertices();
        AIVector3D.Buffer pos = aiMesh.mVertices();
        AIVector3D.Buffer nor = aiMesh.mNormals();
        AIVector3D.Buffer uv = aiMesh.mTextureCoords(0);
        AIVector3D.Buffer tan = aiMesh.mTangents();
        AIVector3D.Buffer bit = aiMesh.mBitangents();
        org.lwjgl.assimp.AIColor4D.Buffer col = aiMesh.mColors(0);

        float[] positions = new float[n * 3];
        java.nio.FloatBuffer packed = org.lwjgl.system.MemoryUtil.memCallocFloat(Math.max(n * Vertex.FLOATS, 1));
        for (int i = 0; i < n; i++) {
            int o = i * Vertex.FLOATS;
            AIVector3D v = pos.get(i);
            float x = v.x(), y = v.y(), z = v.z();
            positions[i * 3] = x; positions[i * 3 + 1] = y; positions[i * 3 + 2] = z;
            packed.put(o, x).put(o + 1, y).put(o + 2, z);
            if (nor != null) { AIVector3D t = nor.get(i); packed.put(o + 3, t.x()).put(o + 4, t.y()).put(o + 5, t.z()); }
            if (uv != null) { AIVector3D t = uv.get(i); packed.put(o + 6, t.x()).put(o + 7, t.y()); }
            if (tan != null) { AIVector3D t = tan.get(i); packed.put(o + 8, t.x()).put(o + 9, t.y()).put(o + 10, t.z()); }
            if (bit != null) { AIVector3D t = bit.get(i); packed.put(o + 11, t.x()).put(o + 12, t.y()).put(o + 13, t.z()); }
            if (col != null) {
                org.lwjgl.assimp.AIColor4D c = col.get(i);
                packed.put(o + 14, c.r()).put(o + 15, c.g()).put(o + 16, c.b()).put(o + 17, c.a());
            } else {
                packed.put(o + 14, 1f).put(o + 15, 1f).put(o + 16, 1f).put(o + 17, 1f);   // white
            }
        }
        packed.limit(n * Vertex.FLOATS);
        return new MeshData(positions, extractIndices(aiMesh), packed);
    }

    private static IntBuffer extractIndices(AIMesh aiMesh) {
        int count = 0;
        AIFace.Buffer faces = aiMesh.mFaces();
        for (int i = 0; i < aiMesh.mNumFaces(); i++) count += faces.get(i).mNumIndices();
        IntBuffer buffer = BufferUtils.createIntBuffer(count);
        for (int i = 0; i < aiMesh.mNumFaces(); i++) {
            AIFace face = faces.get(i);
            IntBuffer faceIndices = face.mIndices();
            for (int j = 0; j < face.mNumIndices(); j++) buffer.put(faceIndices.get(j));
        }
        buffer.flip();
        return buffer;
    }

    // ---- Material processing ----

    private static Material extractMaterial(AIMesh aiMesh, AIScene scene, String directory, int entity) {
        if (aiMesh.mMaterialIndex() < 0) {
            return defaultMaterial();
        }

        AIMaterial aiMaterial = AIMaterial.create(
                scene.mMaterials().get(aiMesh.mMaterialIndex())
        );

        try (MemoryStack stack = MemoryStack.stackPush()) {
            AIColor4D color = AIColor4D.create();

            Vector3f ambient = new Vector3f(0.2f, 0.2f, 0.2f);
            if (aiGetMaterialColor(aiMaterial, AI_MATKEY_COLOR_AMBIENT, aiTextureType_NONE, 0, color) == aiReturn_SUCCESS) {
                ambient.set(color.r(), color.g(), color.b());
            }

            float shininess = 32.0f;
            float[] shinArr = new float[1];
            if (aiGetMaterialFloatArray(aiMaterial, AI_MATKEY_SHININESS, aiTextureType_NONE, 0, shinArr, null) == aiReturn_SUCCESS) {
                shininess = shinArr[0];
            }

            Texture diffuse  = loadTexture(aiMaterial, aiTextureType_DIFFUSE,  directory, stack, entity);
            Texture specular = loadTexture(aiMaterial, aiTextureType_SPECULAR, directory, stack, entity);
            // aiTextureType_* are enum values, not bit flags: try each slot in turn.
            // glTF normal maps arrive as NORMALS; an OBJ's "map_bump"/"bump" usually arrives as HEIGHT.
            Texture normal = loadTexture(aiMaterial, aiTextureType_NORMALS, directory, stack, entity, true, false);
            if (normal == null) normal = loadTexture(aiMaterial, aiTextureType_HEIGHT, directory, stack, entity, true, true);

            return new Material("entity" + entity, ambient, diffuse, specular, normal, shininess);
        }
    }

    private static Texture loadTexture(AIMaterial mat, int type, String directory, MemoryStack stack, int entity) {
        return loadTexture(mat, type, directory, stack, entity, false, false);
    }

    /**
     * @param linear        load as non-colour data (normal maps)
     * @param heightToNormal convert greyscale images to normal maps: in a "bump" slot those are height maps,
     *                       which would bend every normal if sampled as a normal map
     */
    private static Texture loadTexture(AIMaterial mat, int type, String directory, MemoryStack stack, int entity,
                                       boolean linear, boolean heightToNormal) {
        AIString path = AIString.calloc(stack);

        int result = aiGetMaterialTexture(mat, type, 0, path,
                (IntBuffer) null, null, null, null, null, null);

        if (result != aiReturn_SUCCESS) return null;

        String resolved = resolveTexturePath(path.dataString(), directory);
        if (resolved == null) return null;

        if (heightToNormal) {
            // Already converted (in the parallel prefetch, or by an earlier material using the same file)?
            Texture converted = AssetManager.get(Texture.class, Texture.cacheKey(resolved, true, true));
            if (converted != null) return converted;
            if (TextureCache.isHeightMap(resolved)) return Texture.normalMapFromHeight(resolved, entity);
        }
        // Shared: a file used by many materials becomes one GPU texture.
        return Texture.load(resolved, entity, linear);
    }

    private static String resolveTexturePath(String texPath, String directory) {
        File file = new File(directory, texPath);
        if (!redegs.engine.engine.system.asset.FileStatCache.exists(file)) file = new File(texPath);
        return redegs.engine.engine.system.asset.FileStatCache.exists(file) ? file.getAbsolutePath() : null;
    }

    /** Path of a material's first texture of {@code type}, or null. */
    private static String texturePath(AIMaterial mat, int type, String directory) {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            AIString path = AIString.calloc(stack);
            if (aiGetMaterialTexture(mat, type, 0, path, (IntBuffer) null, null, null, null, null, null) != aiReturn_SUCCESS) {
                return null;
            }
            return resolveTexturePath(path.dataString(), directory);
        }
    }

    /**
     * Decodes every texture the model uses on all cores before the meshes are built (the GL uploads that follow
     * must stay on this thread). Big OBJ scenes reference hundreds of textures, and decoding them one by one
     * was nearly all of the load time.
     */
    private static void prefetchTextures(AIScene scene, String directory) {
        java.util.Set<String> images = new java.util.LinkedHashSet<>();
        java.util.Set<String> normals = new java.util.LinkedHashSet<>();
        java.util.Set<String> heightMaps = new java.util.LinkedHashSet<>();
        for (int i = 0; i < scene.mNumMaterials(); i++) {
            AIMaterial mat = AIMaterial.create(scene.mMaterials().get(i));
            addIfNotLoaded(images, texturePath(mat, aiTextureType_DIFFUSE, directory), false);
            addIfNotLoaded(images, texturePath(mat, aiTextureType_SPECULAR, directory), false);
            String normal = texturePath(mat, aiTextureType_NORMALS, directory);
            if (normal != null) {
                addIfNotLoaded(normals, normal, true);
            } else {
                String height = texturePath(mat, aiTextureType_HEIGHT, directory);
                if (height != null && AssetManager.get(Texture.class, Texture.cacheKey(height, true, true)) == null) {
                    heightMaps.add(height);
                }
            }
        }
        TextureCache.prefetch(images, normals, heightMaps);
    }

    private static void addIfNotLoaded(java.util.Set<String> into, String path, boolean linear) {
        if (path != null && AssetManager.get(Texture.class, Texture.cacheKey(path, linear, false)) == null) into.add(path);
    }

    private static Material defaultMaterial() {
        String default_name = "defaultMaterial";
        Material m = AssetManager.get(Material.class, default_name);
        if (m != null) {
            return  m;
        } else {
            return new Material(default_name, new Vector3f(0.8f, 0.8f, 0.8f), null, null, null, 32.0f);
        }

    }
}