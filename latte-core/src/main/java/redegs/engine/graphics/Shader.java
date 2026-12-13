package redegs.engine.graphics;

import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.lwjgl.BufferUtils;
import org.lwjgl.system.MemoryStack;

import java.nio.FloatBuffer;
import java.nio.IntBuffer;

import static org.lwjgl.opengl.GL20.*;

public class Shader {
    private int id;

    public Shader(String fragment_source, String vertex_source) {
        IntBuffer status = BufferUtils.createIntBuffer(1);
        int fs_id, vs_id;

        fs_id = glCreateShader(GL_FRAGMENT_SHADER);
        glShaderSource(fs_id, fragment_source);
        glCompileShader(fs_id);

        glGetShaderiv(fs_id, GL_COMPILE_STATUS, status);
        if (status.get(0) == GL_FALSE) {
            int infoLogLength = glGetShaderi(fs_id, GL_INFO_LOG_LENGTH);
            String infoLog = glGetShaderInfoLog(fs_id, infoLogLength);
            System.err.println("Fragment shader compilation failed: " + infoLog);
            System.err.println(fragment_source);
        }

        vs_id = glCreateShader(GL_VERTEX_SHADER);
        glShaderSource(vs_id, vertex_source);
        glCompileShader(vs_id);

        glGetShaderiv(vs_id, GL_COMPILE_STATUS, status);
        if (status.get(0) == GL_FALSE) {
            int infoLogLength = glGetShaderi(vs_id, GL_INFO_LOG_LENGTH);
            String infoLog = glGetShaderInfoLog(vs_id, infoLogLength);
            System.err.println("Vertex shader compilation failed: " + infoLog);
            System.err.println(vertex_source);
        }



        this.id = glCreateProgram();
        glAttachShader(this.id, vs_id);
        glAttachShader(this.id, fs_id);
        glLinkProgram(this.id);
        glValidateProgram(this.id);

        glGetProgramiv(this.id, GL_LINK_STATUS, status);
        if (status.get(0) == GL_FALSE) {
            String infoLog = glGetProgramInfoLog(this.id, glGetProgrami(this.id, GL_INFO_LOG_LENGTH));
            System.err.println("Shader program link failed: " + infoLog);
        }

        glDeleteShader(vs_id);
        glDeleteShader(fs_id);

    }

    private Shader(int programId) {
        this.id = programId;
    }

    /** A shader that failed to compile or link: {@link #getMessage()} is the driver's log. */
    public static final class CompileException extends Exception {
        public final String stage;

        public CompileException(String stage, String log) {
            super(log);
            this.stage = stage;
        }
    }

    /**
     * Compiles and links a program, throwing (with the driver's log) instead of printing on failure.
     * GL thread only.
     */
    public static Shader compile(String fragment_source, String vertex_source) throws CompileException {
        int vs = compileStage(GL_VERTEX_SHADER, vertex_source, "vertex");
        int fs;
        try {
            fs = compileStage(GL_FRAGMENT_SHADER, fragment_source, "fragment");
        } catch (CompileException e) {
            glDeleteShader(vs);
            throw e;
        }
        int program = glCreateProgram();
        glAttachShader(program, vs);
        glAttachShader(program, fs);
        glLinkProgram(program);
        glDeleteShader(vs);
        glDeleteShader(fs);
        if (glGetProgrami(program, GL_LINK_STATUS) == GL_FALSE) {
            String log = glGetProgramInfoLog(program, glGetProgrami(program, GL_INFO_LOG_LENGTH));
            glDeleteProgram(program);
            throw new CompileException("link", log);
        }
        return new Shader(program);
    }

    private static int compileStage(int type, String source, String stage) throws CompileException {
        int id = glCreateShader(type);
        glShaderSource(id, source);
        glCompileShader(id);
        if (glGetShaderi(id, GL_COMPILE_STATUS) == GL_FALSE) {
            String log = glGetShaderInfoLog(id, glGetShaderi(id, GL_INFO_LOG_LENGTH));
            glDeleteShader(id);
            throw new CompileException(stage, log);
        }
        return id;
    }

    /** Frees the GL program. The shader must not be used afterwards. */
    public void destroy() {
        if (id != 0) glDeleteProgram(id);
        id = 0;
        locations.clear();
    }

    public void use() {
        glUseProgram(this.id);
    }

    /**
     * Uniform locations never change after linking, so each name is looked up once and remembered.
     * (glGetUniformLocation is a string search in the driver; it ran for every uniform on every draw.)
     * Missing uniforms are cached too (-1), and glUniform* ignores -1, as before.
     */
    private final java.util.HashMap<String, Integer> locations = new java.util.HashMap<>();

    public int location(String name) {
        Integer cached = locations.get(name);
        if (cached != null) return cached;
        int location = glGetUniformLocation(this.id, name);
        locations.put(name, location);
        return location;
    }

    public int getId() {
        return id;
    }











    public void setUniform1f(String name, float v1) {
        int location = location(name);
        glUniform1f(location, v1);
    }

    public void setUniform2f(String name, float v1, float v2) {
        int location = location(name);
        glUniform2f(location, v1, v2);
    }

    public void setUniform3f(String name, float v1, float v2, float v3) {
        int location = location(name);
        glUniform3f(location, v1, v2, v3);
    }

    public void setUniform3f(String name, Vector3f vector) {
        int location = location(name);
        glUniform3f(location, vector.x, vector.y, vector.z);
    }

    public void setUniform4f(String name, float v1, float v2, float v3, float v4) {
        int location = location(name);
        glUniform4f(location, v1, v2, v3, v4);
    }

    public void setUniform1i(String name, int v1) {
        int location = location(name);
        glUniform1i(location, v1);
    }

    public void setUniform2i(String name, int v1, int v2) {
        int location = location(name);
        glUniform2i(location, v1, v2);
    }

    public void setUniform3i(String name, int v1, int v2, int v3) {
        int location = location(name);
        glUniform3i(location, v1, v2, v3);
    }

    public void setUniform4i(String name, int v1, int v2, int v3, int v4) {
        int location = location(name);
        glUniform4i(location, v1, v2, v3, v4);
    }

    public void setUniformMat4(String name, FloatBuffer mat) {
        int location = location(name);
        glUniformMatrix4fv(location, false, mat);
    }

    public void setUniformMat4(String name, Matrix4f matrix) {
        int location = location(name);
        try (MemoryStack stack = MemoryStack.stackPush()) {
            FloatBuffer buffer = stack.mallocFloat(16);
            matrix.get(buffer);
            glUniformMatrix4fv(location, false, buffer);
        }
    }

    public void setUniformMat3(String name, Matrix3f matrix) {
        int location = location(name);
        try (MemoryStack stack = MemoryStack.stackPush()) {
            FloatBuffer buffer = stack.mallocFloat(9);
            matrix.get(buffer);
            glUniformMatrix3fv(location, false, buffer);
        }
    }















    public static String VertexShader_position = """
    #version 330 core
    layout (location = 0) in vec3 aPos;

    void main()
    {
        gl_Position = vec4(aPos.x, aPos.y, aPos.z, 1.0);
    }
    """;

    public static String FragmentShader_position = """
    #version 330 core
    out vec4 FragColor;
        
    void main()
    {
        FragColor = vec4(1.0f, 0.5f, 0.2f, 1.0f);
    }
    """;

    public static String VertexShader_positionColor = """
    #version 330 core
    layout (location = 0) in vec3 aPos;
    layout (location = 1) in vec3 aColor;
    
    out vec3 color;
    
    void main()
    {
        gl_Position = vec4(aPos.x, aPos.y, aPos.z, 1.0);
        color = aColor;
    }
    """;

    public static String FragmentShader_positionColor = """
    #version 330 core
    out vec4 FragColor;
        
    in vec3 color;
    
    void main()
    {
        FragColor = vec4(color.x, color.y, color.z, 1.0f);
    }
    """;

    public static String VertexShader_positionColorUV = """
    #version 330 core
    layout (location = 0) in vec3 aPos;
    layout (location = 1) in vec3 aColor;
    layout (location = 2) in vec2 aUV;
    
    out vec3 color;
    out vec2 uv;
    
    void main()
    {
        gl_Position = vec4(aPos.x, aPos.y, aPos.z, 1.0);
        color = aColor;
        uv = aUV;       
    }
    """;

    public static String FragmentShader_positionColorUV = """
    #version 330 core
    out vec4 FragColor;
        
    in vec3 color;
    in vec2 uv;
    
    uniform sampler2D texture0;
    
    void main()
    {
        FragColor = texture(texture0, uv) * vec4(color.xyz, 1.0f);
    }
    """;

    public static String VertexShader_camera = """
    #version 330 core
    #extension GL_NV_shader_buffer_load : enable
    
    layout (location = 0) in vec3 aPos;
    layout (location = 1) in vec3 aColor;
    layout (location = 2) in vec2 aUV;
       
    layout (std140) uniform CameraInfo {
        mat4 proj;
        mat4 view;
    };
    
    uniform mat4 model;
    
    out vec3 color;
    out vec2 uv;
    
    void main()
    {
        gl_Position = proj * view * model * vec4(aPos, 1.0);
        color = aColor;
        uv = aUV;       
    }
    """;

    public static String FragmentShader_camera = """
    #version 330 core
    out vec4 FragColor;
        
    in vec3 color;
    in vec2 uv;
    
    uniform sampler2D texture0;
    
    void main()
    {
        FragColor = texture(texture0, uv);
    }
    """;

    public static String VertexShader_lit = """
    #version 330 core
    #extension GL_NV_shader_buffer_load : enable
    
    layout (location = 0) in vec3 aPos;
    layout (location = 1) in vec3 aNormal;
    layout (location = 2) in vec2 aUV;
       
    layout (std140) uniform CameraInfo {
        mat4 proj;
        mat4 view;
    };
    
    uniform mat4 model;
    
    out vec3 normal;
    out vec3 fragPos;
    out vec2 uv;
    
    void main()
    {
        gl_Position = proj * view * model * vec4(aPos, 1.0);
        
    
        normal = aNormal;
        fragPos = vec3(model * vec4(aPos, 1.0));
        uv = aUV;       
    }
    """;

    public static String FragmentShader_lit = """
    #version 330 core
    out vec4 FragColor;
        
    in vec3 normal;
    in vec3 fragPos;
    in vec2 uv;
    
    uniform sampler2D texture0;
    uniform vec3 lightPos;
    
    void main()
    {
    
        vec3 lightColor = vec3(1.0, 0.0, 0.0);
    
        vec3 norm = normalize(normal);
        vec3 lightDir = normalize(lightPos - fragPos); 
        float diff = max(dot(norm, lightDir), 0.0);
        vec3 diffuse = diff * lightColor;
        
        vec3 ambient = vec3(0.1f);
        vec4 objectColor = texture(texture0, uv);
        
        vec3 result = (ambient + diffuse) * objectColor.xyz;
        FragColor = vec4(result, 1.0);
        
    }
    """;


    public static String VertexShader_geometry = """
    #version 330 core
    
    layout (location = 0) in vec3 aPos;
    layout (location = 1) in vec3 aNormal;
    layout (location = 2) in vec2 aUV;
    layout (location = 3) in vec3 aTangent;
    layout (location = 4) in vec3 aBitangent;
            
    
    out vec3 FragPos;
    out vec2 TexCoords;
    out vec3 Normal;
    out mat3 TBN;
    
               
    layout (std140) uniform CameraInfo {
        mat4 proj;
        mat4 view;
    };
    
    uniform mat4 model;
    uniform mat3 normalMatrix;
    
    void main()
    {
        vec4 worldPos = model * vec4(aPos, 1.0);
    
        FragPos = worldPos.xyz;
        TexCoords = aUV;

        vec3 N = normalize(normalMatrix * aNormal);
        vec3 T = normalMatrix * aTangent;
        T = T - dot(T, N) * N;                            // re-orthogonalize (Gram-Schmidt)
        // Meshes without UVs have no tangents: pick any direction along the surface so nothing turns NaN.
        if (dot(T, T) < 1e-10) T = cross(N, abs(N.x) < 0.9 ? vec3(1.0, 0.0, 0.0) : vec3(0.0, 1.0, 0.0));
        T = normalize(T);
        // Keep Assimp's handedness, so mirrored UVs don't flip the bumps (default to right-handed).
        vec3 B = cross(N, T) * (dot(cross(N, T), normalMatrix * aBitangent) < 0.0 ? -1.0 : 1.0);
    
        Normal = N;
        TBN = mat3(T, B, N);
            
        gl_Position = proj * view * worldPos;     
    }
    """;

    public static String FragmentShader_geometry = """
    #version 330 core
    layout (location = 0) out vec4 gPosition;   // xyz = world position, w = shininess
    layout (location = 1) out vec3 gNormal;
    layout (location = 2) out vec4 gAlbedoSpec;
    layout (location = 3) out vec3 gGeomNormal; // interpolated vertex normal, without normal-map detail
       
    in vec2 TexCoords;
    in vec3 FragPos;
    in vec3 Normal;
    in mat3 TBN;
    
    layout (std140) uniform CameraInfo {
        mat4 proj;
        mat4 view;
    };
    
    struct Material {
        vec3 ambient;
        sampler2D diffuse;
        sampler2D specular;
        sampler2D normal;
        float shininess;
    };
    
    uniform Material material;
    uniform vec3 view_pos;
    uniform int useNormalMap;   // 0 = ignore normal maps (View > Normal maps > Enabled)
    


    void main()
    {
    
        gPosition = vec4(FragPos, max(material.shininess, 1.0)); // world-space position + shininess
        
        // Only x and y are read (z is rebuilt), so normal maps can be stored as two-channel BC5.
        vec2 nxy = texture(material.normal, TexCoords).rg * 2.0 - 1.0;
        vec3 n = useNormalMap == 1 ? vec3(nxy, sqrt(max(1.0 - dot(nxy, nxy), 0.0))) : vec3(0.0, 0.0, 1.0);
        gNormal = normalize(TBN * n);
        // The smooth surface normal: SSAO and shadow offsets use this, so normal-map detail doesn't make them shimmer.
        gGeomNormal = normalize(Normal);
        
        gAlbedoSpec.rgb = texture(material.diffuse, TexCoords).rgb;  // diffuse color
        gAlbedoSpec.a   = texture(material.specular, TexCoords).r;   // specular intensity
        
    }
    """;


    public static String VertexShader_lighting = """
    #version 330 core
    #extension GL_NV_shader_buffer_load : enable
    
    layout (location = 0) in vec3 aPos;
    layout (location = 1) in vec3 aNormal;
    layout (location = 2) in vec2 aUV;
    layout (location = 3) in vec3 aTangent;
    layout (location = 4) in vec3 aBitangent;
    
    out vec2 TexCoords;
    
    void main() {
        TexCoords = aUV;
       
        gl_Position = vec4(aPos, 1.0);
    }
    """;

    public static String FragmentShader_lighting = """
                    #version 330 core
                       out vec4 FragColor;
            
                       in vec2 TexCoords;
            
                       struct PointLight {
                           vec3 position;
                           vec3 color;
                           float intensity;
                           float radius;      // range (area lights: from the shape's surface)
                           int shadowIndex;   // -1 = no shadow map this frame
                           float reach;       // range from the centre (shadow far plane)
                           // Area lights (AreaLightSource): 0 = point, 1 sphere, 2 tube, 3 rectangle, 4 disc, 5 box
                           int shape;
                           vec3 axisX;        // unit world axes of the light's Transform
                           vec3 axisY;
                           vec3 axisZ;
                           vec3 halfSize;     // sphere/disc: x = radius; tube: x = half length, y = radius; rect: x, z; box: xyz
                           float sizeRadius;  // the shape as one radius (highlight widening)
                           float shadowSoftRadius;
                           int twoSided;      // rect/disc: shine both ways instead of down local -Y
                       };
            
                       struct DirectionalLight {
                           vec3 direction;
                           vec3 ambient;
                           vec3 diffuse;
                           vec3 specular;
                       };
            
                       uniform sampler2D gPosition;
                       uniform sampler2D gNormal;
                       uniform sampler2D gAlbedoSpec;
                       uniform sampler2D gGeomNormal;       // smooth vertex normal (no normal map)
                       // Sun shadows: cascaded maps in a texture array, compared in hardware (bilinear).
                       uniform sampler2DArrayShadow sunShadowMaps;
                       uniform int sunShadowEnabled;
                       uniform int cascadeCount;
                       uniform mat4 cascadeMatrix[4];       // world -> cascade clip space
                       uniform float cascadeTexel[4];       // world size of one texel
                       uniform float cascadeDepthRange[4];  // world depth covered
                       uniform float sunShadowSoftness;     // filter half-width in texels
                       uniform int cascadeDebugView;
                       uniform sampler2D ssao;          // ambient occlusion (1 = open, 0 = occluded)
                       uniform int ssaoDebugView;
                       uniform int normalDebugView;     // show the G-buffer normals as colours
            
                       uniform vec3 viewPos;
                       uniform int light_count;
                       uniform PointLight lights[16];   // RenderPass.MAX_LIGHTS
                       uniform DirectionalLight dir_light;

                       // Image-based lighting from the sky (EnvironmentLighting).
                       uniform int iblEnabled;
                       uniform samplerCube envMap;      // prefiltered: mip = roughness * envMaxLod
                       uniform float envMaxLod;
                       uniform vec3 envSH[9];           // diffuse irradiance / pi, times sky intensity
                       uniform float envSpecular;       // reflection strength, times sky intensity
                       uniform vec2 envRotation;        // (cos, sin) of the sky's rotation, as in the skybox

                       vec3 skyDir(vec3 d) {
                           return vec3(envRotation.x * d.x - envRotation.y * d.z, d.y, envRotation.y * d.x + envRotation.x * d.z);
                       }
                       vec3 skyIrradiance(vec3 n) {
                           n = skyDir(n);
                           vec3 e = envSH[0] * 0.282095
                                  + envSH[1] * (0.488603 * n.y) + envSH[2] * (0.488603 * n.z) + envSH[3] * (0.488603 * n.x)
                                  + envSH[4] * (1.092548 * n.x * n.y) + envSH[5] * (1.092548 * n.y * n.z)
                                  + envSH[6] * (0.315392 * (3.0 * n.z * n.z - 1.0)) + envSH[7] * (1.092548 * n.x * n.z)
                                  + envSH[8] * (0.546274 * (n.x * n.x - n.y * n.y));
                           return max(e, vec3(0.0));
                       }

                       // Point light shadows: depth cubemaps holding distance / radius.
                       uniform samplerCubeShadow pointShadowMaps[4];
                       uniform float pointShadowMapSize;
                       uniform float pointShadowBias;
                       uniform float pointShadowSoftness;

                       // GLSL 3.30 only allows constant indices into sampler arrays.
                       float samplePointShadow(int index, vec4 coord) {
                           if (index == 0) return texture(pointShadowMaps[0], coord);
                           if (index == 1) return texture(pointShadowMaps[1], coord);
                           if (index == 2) return texture(pointShadowMaps[2], coord);
                           return texture(pointShadowMaps[3], coord);
                       }

                       const vec3 shadowOffsets[20] = vec3[](
                           vec3( 1, 1, 1), vec3( 1,-1, 1), vec3(-1,-1, 1), vec3(-1, 1, 1),
                           vec3( 1, 1,-1), vec3( 1,-1,-1), vec3(-1,-1,-1), vec3(-1, 1,-1),
                           vec3( 1, 1, 0), vec3( 1,-1, 0), vec3(-1,-1, 0), vec3(-1, 1, 0),
                           vec3( 1, 0, 1), vec3(-1, 0, 1), vec3( 1, 0,-1), vec3(-1, 0,-1),
                           vec3( 0, 1, 1), vec3( 0,-1, 1), vec3( 0,-1,-1), vec3( 0, 1,-1)
                       );

                       // 0 = fully lit, 1 = fully shadowed.
                       float calcPointShadow(int i, vec3 fragPos, vec3 normal, float NdotL) {
                           int index = lights[i].shadowIndex;
                           if (index < 0) return 0.0;

                           float far = lights[i].reach;
                           float dist = length(fragPos - lights[i].position);

                           // Push the lookup point off the surface by about a texel to stop self-shadowing stripes.
                           float texel = 2.0 * dist / pointShadowMapSize;
                           vec3 offsetPos = fragPos + normal * texel * (1.0 + 2.0 * (1.0 - clamp(NdotL, 0.0, 1.0)));
                           vec3 toFrag = offsetPos - lights[i].position;
                           float ref = (length(toFrag) - pointShadowBias) / far;
                           if (ref >= 1.0) return 0.0;

                           // Area lights: a bigger light gives softer shadows.
                           float radius = pointShadowSoftness * dist + 0.5 * lights[i].shadowSoftRadius;
                           if (radius <= 0.0) return 1.0 - samplePointShadow(index, vec4(toFrag, ref));

                           float lit = 0.0;
                           for (int k = 0; k < 20; k++) {
                               lit += samplePointShadow(index, vec4(toFrag + shadowOffsets[k] * radius, ref));
                           }
                           return 1.0 - lit / 20.0;
                       }
            
                       // ---- Area lights: "representative point" shading (Karis 2013) ----

                       // Point of light i's shape nearest to p (p itself when inside the shape).
                       vec3 closestOnShape(int i, vec3 p) {
                           vec3 c = lights[i].position;
                           vec3 h = lights[i].halfSize;
                           vec3 ax = lights[i].axisX, ay = lights[i].axisY, az = lights[i].axisZ;
                           vec3 d = p - c;
                           vec3 l = vec3(dot(d, ax), dot(d, ay), dot(d, az));   // p in the light's local space
                           int s = lights[i].shape;
                           if (s == 1) {                                         // sphere
                               float len = length(d);
                               return len <= h.x ? p : c + d * (h.x / len);
                           }
                           if (s == 2) {                                         // tube along local X
                               vec3 q = c + ax * clamp(l.x, -h.x, h.x);
                               vec3 dq = p - q;
                               float len = length(dq);
                               return len <= h.y ? p : q + dq * (h.y / len);
                           }
                           if (s == 3) return c + ax * clamp(l.x, -h.x, h.x) + az * clamp(l.z, -h.z, h.z);   // rectangle
                           if (s == 4) {                                         // disc
                               vec2 r = l.xz;
                               float len = length(r);
                               if (len > h.x) r *= h.x / len;
                               return c + ax * r.x + az * r.y;
                           }
                           if (s == 5) return c + ax * clamp(l.x, -h.x, h.x) + ay * clamp(l.y, -h.y, h.y) + az * clamp(l.z, -h.z, h.z);
                           return c;
                       }

                       // Point of light i's shape nearest to the ray p + t*r (where a mirror would see the light).
                       vec3 closestToRay(int i, vec3 p, vec3 r) {
                           vec3 c = lights[i].position;
                           vec3 h = lights[i].halfSize;
                           int s = lights[i].shape;
                           if (s == 1 || s == 2) {
                               vec3 L = c - p;
                               float rad = h.x;
                               if (s == 2) {
                                   // Nearest point of the tube's axis to the ray, then the tube's radius around it.
                                   vec3 a = c - lights[i].axisX * h.x - p;
                                   vec3 Ld = lights[i].axisX * (2.0 * h.x);
                                   float rdLd = dot(r, Ld);
                                   float t = (dot(r, a) * rdLd - dot(a, Ld)) / max(dot(Ld, Ld) - rdLd * rdLd, 1e-6);
                                   L = a + clamp(t, 0.0, 1.0) * Ld;
                                   rad = h.y;
                               }
                               vec3 toRay = dot(L, r) * r - L;
                               float len = length(toRay);
                               return len > 1e-5 ? p + L + toRay * clamp(rad / len, 0.0, 1.0) : p + L;
                           }
                           if (s == 3 || s == 4) {
                               // Where the ray hits the light's plane, clamped onto the shape.
                               vec3 n = lights[i].axisY;
                               float denom = dot(r, n);
                               if (abs(denom) > 1e-4) {
                                   float t = dot(c - p, n) / denom;
                                   if (t > 0.0) return closestOnShape(i, p + r * t);
                               }
                               return closestOnShape(i, p + r * length(c - p));
                           }
                           // Box: the point of the ray nearest the centre, clamped into the box.
                           float t = max(dot(c - p, r), 0.0);
                           return closestOnShape(i, p + r * t);
                       }

                       // Shadow of cascade c (0 = lit, 1 = shadowed); edge = how close to the cascade's border (0..1).
                       float cascadeShadow(int c, vec3 fragPos, vec3 normal, float NdotL, out float edge) {
                           float texel = cascadeTexel[c];
                           // Normal offset scaled to the filter: a wider filter reads depths further from the
                           // pixel, which on a sloped surface needs more clearance (else acne stripes).
                           float slope = sqrt(max(1.0 - NdotL * NdotL, 0.0)) / max(NdotL, 0.2);   // tan of the light angle
                           vec3 offsetPos = fragPos + normal * texel * (0.75 + sunShadowSoftness * 0.75 + 0.5 * slope);
                           vec4 ls = cascadeMatrix[c] * vec4(offsetPos, 1.0);
                           vec3 p = ls.xyz / ls.w * 0.5 + 0.5;
                           edge = max(abs(p.x - 0.5), abs(p.y - 0.5)) * 2.0;
                           if (p.z > 1.0) return 0.0;
                           float ref = p.z - 0.5 * texel / cascadeDepthRange[c];
                           float size = float(textureSize(sunShadowMaps, 0).x);
                           // Grid of bilinear (hardware PCF) taps: smooth edges without stair-steps.
                           float r = sunShadowSoftness;
                           int n = r <= 0.75 ? 1 : (r <= 1.5 ? 3 : 4);
                           float stepT = n == 1 ? 0.0 : (2.0 * r) / float(n - 1);
                           float lit = 0.0;
                           for (int y = 0; y < n; y++) {
                               for (int x = 0; x < n; x++) {
                                   vec2 o = (vec2(x, y) * stepT - r * float(n > 1)) / size;
                                   lit += texture(sunShadowMaps, vec4(p.xy + o, float(c), ref));
                               }
                           }
                           return 1.0 - lit / float(n * n);
                       }

                       // 0 = fully lit, 1 = fully shadowed.
                       int shadowCascade = -1;   // for the debug view
                       float calcShadow(vec3 fragPos, vec3 normal, vec3 lightDir) {
                           shadowCascade = -1;
                           if (sunShadowEnabled == 0) return 0.0;
                           float NdotL = clamp(dot(normal, lightDir), 0.0, 1.0);
                           for (int c = 0; c < cascadeCount; c++) {
                               // First cascade that contains the point (with room for the filter).
                               vec4 ls = cascadeMatrix[c] * vec4(fragPos, 1.0);
                               vec3 p = ls.xyz / ls.w * 0.5 + 0.5;
                               float margin = (sunShadowSoftness + 2.0) / float(textureSize(sunShadowMaps, 0).x);
                               if (any(lessThan(p.xy, vec2(margin))) || any(greaterThan(p.xy, vec2(1.0 - margin)))) continue;
                               if (p.z > 0.999) continue;   // beyond this cascade's depth range (below its sphere): try the next
                               shadowCascade = c;
                               float edge;
                               float s = cascadeShadow(c, fragPos, normal, NdotL, edge);
                               // Blend into the next cascade near the border so the switch isn't visible;
                               // the last one fades out to "lit" at the shadow distance.
                               float blend = smoothstep(0.8, 0.95, edge);
                               if (blend > 0.0) {
                                   float e2;
                                   float next = c + 1 < cascadeCount ? cascadeShadow(c + 1, fragPos, normal, NdotL, e2) : 0.0;
                                   s = mix(s, next, blend);
                               }
                               return s;
                           }
                           return 0.0;
                       }

                       void main() {
                           // Sample G-buffer
                           vec4 PosShine       = texture(gPosition,    TexCoords);
                           vec3 FragPos        = PosShine.xyz;
                           float shininess     = max(PosShine.w, 1.0);  // material shininess (Blinn-Phong exponent)
                           vec3 Normal         = texture(gNormal, TexCoords).rgb;
                           vec3 GeomNormal     = texture(gGeomNormal, TexCoords).rgb;  // for shadow offsets
 
                           
                           vec3 Albedo         = texture(gAlbedoSpec,  TexCoords).rgb;
                           float Specular      = texture(gAlbedoSpec,  TexCoords).a;  // specular strength (map)
            
                           vec3 viewDir  = normalize(viewPos - FragPos);
                           vec3 lightDir = normalize(-dir_light.direction);
            
                           // Directional light
                           float diff = max(dot(Normal, lightDir), 0.0);
            
                           vec3 halfwayDir = normalize(lightDir + viewDir);
                           // No highlight on faces turned away from the light; softened so the terminator isn't a hard line.
                           float spec = pow(max(dot(Normal, halfwayDir), 0.0), shininess) * smoothstep(0.0, 0.1, dot(Normal, lightDir));
            
                           float ao = texture(ssao, TexCoords).r;
                           if (ssaoDebugView == 1) { FragColor = vec4(vec3(ao), 1.0); return; }
                           if (normalDebugView == 1) { FragColor = vec4(Normal * 0.5 + 0.5, 1.0); return; }

                           // AO only darkens indirect (ambient) light; direct light already has shadows.
                           vec3 ambient;
                           if (iblEnabled == 1) {
                               // Blinn-Phong exponent -> GGX roughness (alpha = sqrt(2 / (n + 2)), roughness = sqrt(alpha)).
                               float roughness = sqrt(sqrt(2.0 / (shininess + 2.0)));
                               float NdotV = clamp(dot(Normal, viewDir), 0.0, 1.0);
                               // Fresnel (Schlick, roughness-aware): ~4% head-on, more at grazing angles.
                               float F = 0.04 + (max(1.0 - roughness, 0.04) - 0.04) * pow(1.0 - NdotV, 5.0);
                               F *= Specular;
                               vec3 R = reflect(-viewDir, Normal);
                               vec3 reflection = textureLod(envMap, skyDir(R), roughness * envMaxLod).rgb * envSpecular;
                               ambient = (skyIrradiance(Normal) * Albedo * (1.0 - F) + reflection * F) * ao;
                           } else {
                               ambient = dir_light.ambient * Albedo * ao;
                           }
                           vec3 diffuse  = dir_light.diffuse  * diff * Albedo;
                           vec3 specular = dir_light.specular * spec * Specular;
            
                           float shadow = calcShadow(FragPos, GeomNormal, lightDir);
                           vec3 lighting = ambient + (1.0 - shadow) * (diffuse + specular);
                           if (cascadeDebugView == 1 && shadowCascade >= 0) {
                               vec3 tints[4] = vec3[](vec3(1.0, 0.35, 0.35), vec3(0.35, 1.0, 0.35), vec3(0.35, 0.5, 1.0), vec3(1.0, 1.0, 0.3));
                               lighting = mix(lighting, lighting * tints[shadowCascade] * 1.5 + tints[shadowCascade] * 0.05, 0.6);
                           }
            
                           // Point lights
                           for (int i = 0; i < light_count; i++) {
                               int shape = lights[i].shape;
                               vec3 center = lights[i].position;
                               // Distance from the light's surface (the centre for point lights).
                               vec3 nearest = shape == 0 ? center : closestOnShape(i, FragPos);
                               float distance = length(nearest - FragPos);
                               if (distance >= lights[i].radius) continue;

                               float attenuation = 1.0 - (distance / lights[i].radius);
                               attenuation *= attenuation;

                               // Panels and discs shine down their local -Y unless two-sided.
                               float facing = 1.0;
                               if ((shape == 3 || shape == 4) && lights[i].twoSided == 0) {
                                   facing = smoothstep(-0.01, 0.05, dot(FragPos - center, -lights[i].axisY));
                                   if (facing <= 0.0) continue;
                               }

                               vec3 pointLightDir;   // diffuse: towards the part of the light the surface faces
                               vec3 specDir;         // highlight: towards the part a mirror would see
                               float specNorm = 1.0;
                               if (shape == 0) {
                                   pointLightDir = normalize(center - FragPos);
                                   specDir = pointLightDir;
                               } else {
                                   vec3 toDiff = closestOnShape(i, FragPos + Normal * length(center - FragPos)) - FragPos;
                                   float dl = length(toDiff);
                                   pointLightDir = dl > 1e-4 ? toDiff / dl : Normal;   // inside the light: fully lit

                                   vec3 R = reflect(-viewDir, Normal);
                                   vec3 toSpec = closestToRay(i, FragPos, R) - FragPos;
                                   float ds = length(toSpec);
                                   specDir = ds > 1e-4 ? toSpec / ds : Normal;
                                   // Energy: a bigger light spreads the highlight, so its peak is dimmer.
                                   float a  = sqrt(2.0 / (shininess + 2.0));
                                   float ap = clamp(a + lights[i].sizeRadius / (2.0 * max(ds, 1e-3)), 0.0, 1.0);
                                   specNorm = (a / ap) * (a / ap);
                                   if (shape == 2) specNorm *= a / clamp(a + lights[i].halfSize.x / (2.0 * max(ds, 1e-3)), 0.0, 1.0);
                               }
                               vec3 pointHalfway  = normalize(specDir + viewDir);

                               float NdotL        = dot(Normal, pointLightDir);
                               vec3 pointDiffuse  = max(NdotL, 0.0) * Albedo * lights[i].color;
                               float pointSpec    = pow(max(dot(Normal, pointHalfway), 0.0), shininess) * smoothstep(0.0, 0.1, dot(Normal, specDir)) * specNorm;
                               vec3 pointSpecular = lights[i].color * pointSpec * Specular;

                               float pointShadow  = calcPointShadow(i, FragPos, GeomNormal, dot(GeomNormal, normalize(center - FragPos)));
                               lighting += (pointDiffuse + pointSpecular) * lights[i].intensity * attenuation * facing * (1.0 - pointShadow);
                           }
            
                           FragColor = vec4(lighting, 1.0);
                       }
    """;

    public static String VertexShader_shadowDepth = """
                #version 330 core
                layout (location = 0) in vec3 aPos;
            
                uniform mat4 lightSpaceMatrix;
                uniform mat4 model;
            
                void main()
                {
                    gl_Position = lightSpaceMatrix * model * vec4(aPos, 1.0);
                }
            """;

    public static String FragmentShader_shadowDepth = """
                #version 330 core
            
                void main()
                {
            
                }
            """;

    public static String VertexShader_cubemap = """
    #version 330 core
    layout (location = 0) in vec3 aPos;
    layout (location = 1) in vec3 aNormal;
    layout (location = 2) in vec2 aUV;

    
    out vec3 TexCoords;
    
    uniform mat4 model;
    uniform mat4 proj;
    uniform mat4 view;
    uniform vec2 skyRotation; // (cos, sin) of the sky's turn around the vertical axis

     
    void main()
    {
        TexCoords = vec3(skyRotation.x * aPos.x - skyRotation.y * aPos.z, aPos.y,
                         skyRotation.y * aPos.x + skyRotation.x * aPos.z);
        vec4 pos = proj * view * vec4(aPos, 1.0);
        gl_Position = pos.xyww;
    }
    """;

    public static String FragmentShader_cubemap = """
    #version 330 core
    out vec4 FragColor;
    
    in vec3 TexCoords;
    
    uniform vec3 cameraPos;
    uniform samplerCube skybox;
    uniform float intensity;
        
    void main()
    {   
        FragColor = vec4(texture(skybox, TexCoords).rgb * intensity, 1.0);
    }
    """;


    public static String VertexShader_billboard = """
    #version 330 core
    layout (location = 0) in vec3 pos;
    layout (location = 1) in vec3 Normal;
    layout (location = 2) in vec2 UV;
    
    out vec3 TexCoords;
    out vec2 UvCoords;
    
    uniform mat4 model; // center of billboard;
    uniform mat4 view;
    uniform mat4 proj;
    
    uniform vec3 c_pos;
    uniform float size;
    
    bool ylock = false;
    
    void main()
    {
        UvCoords = vec2(UV.x, 1.0 - UV.y); // images are uploaded top row first (models flip UVs on import to match)
    
        vec3 centerWS = model[3].xyz;
    
        vec3 right;
        vec3 up;
    
        if (ylock)
        {
            // Cylindrical (Y-locked)
            vec3 toCam = c_pos - centerWS;
            toCam.y = 0.0;
            toCam = normalize(toCam);
    
            up = vec3(0.0, 1.0, 0.0);
            right = normalize(cross(up, toCam));
        }
        else
        {
            // Spherical (full facing)
            mat4 invView = inverse(view);
            right = normalize(invView[0].xyz);
            up    = normalize(invView[1].xyz);
        }
    
        vec3 offset =
        right * pos.x * size +
        up    * pos.y * size;
    
        gl_Position = proj * view * vec4(centerWS + offset, 1.0);
    }
    """;

    public static String FragmentShader_billboard = """
    #version 330 core
    out vec4 FragColor;
    
    in vec3 TexCoords;
    in vec2 UvCoords;
    
    uniform sampler2D tex;

    void main()
    {   
        FragColor = texture(tex, UvCoords);
    }
    """;
}
