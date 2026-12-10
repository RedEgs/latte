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

        AIScene scene = aiImportFile(path, flags);
        if (scene == null) {
            throw new RuntimeException("Failed to load model: " + aiGetErrorString());
        }

        List<Mesh> meshes = new ArrayList<>();
        try {
            prefetchTextures(scene, directory);
            processNode(scene.mRootNode(), scene, meshes, directory, entity);
        } finally {
            aiReleaseImport(scene);
            Image.clearCache();
        }
        return meshes;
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
        List<Vertex> vertices = extractVertices(aiMesh);
        IntBuffer indices = extractIndices(aiMesh);
        Material material = extractMaterial(aiMesh, scene, directory, entity);

        ArrayList<Material> materials = new ArrayList<>();
        materials.add(material);

        return new Mesh(vertices, indices, materials);
    }

    private static List<Vertex> extractVertices(AIMesh aiMesh) {
        List<Vertex> vertices = new ArrayList<>();

        AIVector3D.Buffer aiPositions = aiMesh.mVertices();
        AIVector3D.Buffer aiNormals   = aiMesh.mNormals();
        AIVector3D.Buffer aiTexCoords = aiMesh.mTextureCoords(0);
        AIVector3D.Buffer aiTangent = aiMesh.mTangents();
        AIVector3D.Buffer aibiTangent = aiMesh.mBitangents();


        for (int i = 0; i < aiMesh.mNumVertices(); i++) {
            AIVector3D v = aiPositions.get(i);
            Vector3f position = new Vector3f(v.x(), v.y(), v.z());

            Vector3f normal = new Vector3f(0, 0, 0);
            if (aiNormals != null) {
                AIVector3D n = aiNormals.get(i);
                normal.set(n.x(), n.y(), n.z());
            }

            Vector2f uv = new Vector2f(0, 0);
            if (aiTexCoords != null) {
                AIVector3D t = aiTexCoords.get(i);
                uv.set(t.x(), t.y());
            }

            Vector3f tangent = new Vector3f(0, 0, 0);
            if (aiTangent != null) {
                AIVector3D t = aiTangent.get(i);
                tangent.set(t.x(), t.y(), t.z());
            }

            Vector3f bitangent = new Vector3f(0, 0, 0);
            if (aibiTangent != null) {
                AIVector3D t = aibiTangent.get(i);
                bitangent.set(t.x(), t.y(), t.z());
            }


            vertices.add(Vertex.createVertex(position, normal, uv, tangent, bitangent));
        }

        return vertices;
    }

    private static IntBuffer extractIndices(AIMesh aiMesh) {
        List<Integer> indices = new ArrayList<>();

        for (int i = 0; i < aiMesh.mNumFaces(); i++) {
            AIFace face = aiMesh.mFaces().get(i);
            IntBuffer faceIndices = face.mIndices();
            for (int j = 0; j < face.mNumIndices(); j++) {
                indices.add(faceIndices.get(j));
            }
        }

        IntBuffer buffer = BufferUtils.createIntBuffer(indices.size());
        for (int idx : indices) buffer.put(idx);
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
            if (Image.isGreyscale(Image.load(resolved))) return Texture.normalMapFromHeight(resolved, entity);
        }
        // Shared: a file used by many materials becomes one GPU texture.
        return Texture.load(resolved, entity, linear);
    }

    private static String resolveTexturePath(String texPath, String directory) {
        File file = new File(directory, texPath);
        if (!file.exists()) file = new File(texPath);
        return file.exists() ? file.getAbsolutePath() : null;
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
        java.util.Set<String> heightMaps = new java.util.LinkedHashSet<>();
        for (int i = 0; i < scene.mNumMaterials(); i++) {
            AIMaterial mat = AIMaterial.create(scene.mMaterials().get(i));
            addIfNotLoaded(images, texturePath(mat, aiTextureType_DIFFUSE, directory), false);
            addIfNotLoaded(images, texturePath(mat, aiTextureType_SPECULAR, directory), false);
            String normal = texturePath(mat, aiTextureType_NORMALS, directory);
            if (normal != null) {
                addIfNotLoaded(images, normal, true);
            } else {
                String height = texturePath(mat, aiTextureType_HEIGHT, directory);
                if (height != null && AssetManager.get(Texture.class, Texture.cacheKey(height, true, true)) == null) {
                    heightMaps.add(height);
                }
            }
        }
        Image.prefetch(images, heightMaps, Texture.HEIGHT_TO_NORMAL_STRENGTH);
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