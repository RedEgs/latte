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

        glGetShaderiv(this.id, GL_LINK_STATUS, status);
        if (status.get(0) == GL_FALSE) {
            String infoLog = glGetProgramInfoLog(this.id, GL_INFO_LOG_LENGTH);
            System.err.println("Shader program link failed: " + infoLog);
        }

        glDeleteShader(vs_id);
        glDeleteShader(fs_id);

    }

    public void use() {
        glUseProgram(this.id);
    }

    public int getId() {
        return id;
    }











    public void setUniform1f(String name, float v1) {
        int location = glGetUniformLocation(this.id, name);
        glUniform1f(location, v1);
    }

    public void setUniform2f(String name, float v1, float v2) {
        int location = glGetUniformLocation(this.id, name);
        glUniform2f(location, v1, v2);
    }

    public void setUniform3f(String name, float v1, float v2, float v3) {
        int location = glGetUniformLocation(this.id, name);
        glUniform3f(location, v1, v2, v3);
    }

    public void setUniform3f(String name, Vector3f vector) {
        int location = glGetUniformLocation(this.id, name);
        glUniform3f(location, vector.x, vector.y, vector.z);
    }

    public void setUniform4f(String name, float v1, float v2, float v3, float v4) {
        int location = glGetUniformLocation(this.id, name);
        glUniform4f(location, v1, v2, v3, v4);
    }

    public void setUniform1i(String name, int v1) {
        int location = glGetUniformLocation(this.id, name);
        glUniform1i(location, v1);
    }

    public void setUniform2i(String name, int v1, int v2) {
        int location = glGetUniformLocation(this.id, name);
        glUniform2i(location, v1, v2);
    }

    public void setUniform3i(String name, int v1, int v2, int v3) {
        int location = glGetUniformLocation(this.id, name);
        glUniform3i(location, v1, v2, v3);
    }

    public void setUniform4i(String name, int v1, int v2, int v3, int v4) {
        int location = glGetUniformLocation(this.id, name);
        glUniform4i(location, v1, v2, v3, v4);
    }

    public void setUniformMat4(String name, FloatBuffer mat) {
        int location = glGetUniformLocation(this.id, name);
        glUniformMatrix4fv(location, false, mat);
    }

    public void setUniformMat4(String name, Matrix4f matrix) {
        int location = glGetUniformLocation(this.id, name);
        try (MemoryStack stack = MemoryStack.stackPush()) {
            FloatBuffer buffer = stack.mallocFloat(16);
            matrix.get(buffer);
            glUniformMatrix4fv(location, false, buffer);
        }
    }

    public void setUniformMat3(String name, Matrix3f matrix) {
        int location = glGetUniformLocation(this.id, name);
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
        
        vec3 n = useNormalMap == 1 ? texture(material.normal, TexCoords).rgb * 2.0 - 1.0 : vec3(0.0, 0.0, 1.0);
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
                           float radius;
                           int shadowIndex;   // -1 = no shadow map this frame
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
                       uniform sampler2D gShadowmap;        // sun shadow map (depth)
                       uniform int sunShadowEnabled;
                       uniform mat4 sunShadowMatrix;        // world -> sun shadow clip space
                       uniform float sunShadowTexel;        // world size of one shadow-map texel
                       uniform float sunShadowDepthRange;   // world depth covered by the shadow map
                       uniform sampler2D ssao;          // ambient occlusion (1 = open, 0 = occluded)
                       uniform int ssaoDebugView;
                       uniform int normalDebugView;     // show the G-buffer normals as colours
            
                       uniform vec3 viewPos;
                       uniform int light_count;
                       uniform PointLight lights[10];
                       uniform DirectionalLight dir_light;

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

                           float far = lights[i].radius;
                           float dist = length(fragPos - lights[i].position);

                           // Push the lookup point off the surface by about a texel to stop self-shadowing stripes.
                           float texel = 2.0 * dist / pointShadowMapSize;
                           vec3 offsetPos = fragPos + normal * texel * (1.0 + 2.0 * (1.0 - clamp(NdotL, 0.0, 1.0)));
                           vec3 toFrag = offsetPos - lights[i].position;
                           float ref = (length(toFrag) - pointShadowBias) / far;
                           if (ref >= 1.0) return 0.0;

                           float radius = pointShadowSoftness * dist;
                           if (radius <= 0.0) return 1.0 - samplePointShadow(index, vec4(toFrag, ref));

                           float lit = 0.0;
                           for (int k = 0; k < 20; k++) {
                               lit += samplePointShadow(index, vec4(toFrag + shadowOffsets[k] * radius, ref));
                           }
                           return 1.0 - lit / 20.0;
                       }
            
                       // 0 = fully lit, 1 = fully shadowed.
                       float calcShadow(vec3 fragPos, vec3 normal, vec3 lightDir) {
                           if (sunShadowEnabled == 0) return 0.0;

                           // Push the lookup point off the surface (more at grazing angles) instead of a large
                           // depth bias, which would let light leak in where walls meet floors.
                           float NdotL = clamp(dot(normal, lightDir), 0.0, 1.0);
                           vec3 offsetPos = fragPos + normal * sunShadowTexel * (1.0 + 2.0 * (1.0 - NdotL));
                           vec4 lightSpace = sunShadowMatrix * vec4(offsetPos, 1.0);
                           vec3 projCoords = lightSpace.xyz / lightSpace.w * 0.5 + 0.5;

                           // Outside the shadowed area = lit.
                           if (projCoords.z > 1.0 || projCoords.x < 0.0 || projCoords.x > 1.0
                                   || projCoords.y < 0.0 || projCoords.y > 1.0) return 0.0;

                           float currentDepth = projCoords.z;
                           float bias = 0.5 * sunShadowTexel / sunShadowDepthRange;
            
                           // PCF
                           float shadow = 0.0;
                           vec2 texelSize = 1.0 / textureSize(gShadowmap, 0);
                           for (int x = -1; x <= 1; x++) {
                               for (int y = -1; y <= 1; y++) {
                                   float pcfDepth = texture(gShadowmap, projCoords.xy + vec2(x, y) * texelSize).r;
                                   shadow += currentDepth - bias > pcfDepth ? 1.0 : 0.0;
                               }
                           }
                           return shadow / 9.0;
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
                           vec3 ambient  = dir_light.ambient  * Albedo * ao;
                           vec3 diffuse  = dir_light.diffuse  * diff * Albedo;
                           vec3 specular = dir_light.specular * spec * Specular;
            
                           float shadow = calcShadow(FragPos, GeomNormal, lightDir);
                           vec3 lighting = ambient + (1.0 - shadow) * (diffuse + specular);
            
                           // Point lights
                           for (int i = 0; i < light_count; i++) {
                               float distance = length(lights[i].position - FragPos);
                               if (distance >= lights[i].radius) continue;
            
                               vec3 pointLightDir = normalize(lights[i].position - FragPos);
                               vec3 pointHalfway  = normalize(pointLightDir + viewDir);
            
                               float attenuation = 1.0 - (distance / lights[i].radius);
                               attenuation *= attenuation;
            
                               float NdotL        = dot(Normal, pointLightDir);
                               vec3 pointDiffuse  = max(NdotL, 0.0) * Albedo * lights[i].color;
                               float pointSpec    = pow(max(dot(Normal, pointHalfway), 0.0), shininess) * smoothstep(0.0, 0.1, NdotL);
                               vec3 pointSpecular = lights[i].color * pointSpec * Specular;
            
                               float pointShadow  = calcPointShadow(i, FragPos, GeomNormal, dot(GeomNormal, pointLightDir));
                               lighting += (pointDiffuse + pointSpecular) * lights[i].intensity * attenuation * (1.0 - pointShadow);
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

     
    void main()
    {
        TexCoords = aPos;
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
        
    void main()
    {   
        FragColor = texture(skybox, TexCoords); 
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
