package dev.g1ee.hearthandheritage.client.timefreeze;

import com.mojang.blaze3d.opengl.GlSampler;
import com.mojang.blaze3d.opengl.GlStateManager;
import com.mojang.blaze3d.opengl.GlTexture;
import com.mojang.blaze3d.textures.GpuTextureView;
import com.mojang.logging.LogUtils;
import com.zurrtum.create.client.flywheel.backend.Samplers;
import com.zurrtum.create.client.flywheel.backend.gl.GlTextureUnit;
import com.zurrtum.create.client.flywheel.backend.gl.shader.GlProgram;
import dev.g1ee.hearthandheritage.client.mixin.timefreeze.GlBufferAccessor;
import org.lwjgl.opengl.GL33C;
import org.slf4j.Logger;

/**
 * {@link FrozenTextures} for what Create draws with Flywheel, its own renderer: contraptions, machines, and
 * also the game's minecarts and block displays. Its shaders get the same addition as the terrain shader.
 */
public final class FlywheelTextures {
	private static final Logger LOGGER = LogUtils.getLogger();
	/** Not used by Flywheel or by the game. */
	private static final GlTextureUnit UNIT = GlTextureUnit.T10;
	private static final int BLOCK_INDEX = 12;

	private static final String MAIN = "void _flw_main() {";
	private static final String SAMPLE = "flw_sampleColor = texture(flw_diffuseTex, flw_vertexTexCoord);";
	private static final String ADDITION = """
			uniform sampler2D hearthAndHeritage_frozenTex;
			layout(std140) uniform hearthAndHeritage_FrozenBoxes {
			    ivec4 hearthAndHeritage_count;
			    vec4 hearthAndHeritage_boxes[24]; // center and half an edge, forward, right
			};
			vec4 hearthAndHeritage_sample() {
			    vec4 color = texture(flw_diffuseTex, flw_vertexTexCoord);
			    if (hearthAndHeritage_count.x == 0) {
			        return color;
			    }
			    vec4 frozen = texture(hearthAndHeritage_frozenTex, flw_vertexTexCoord);
			    vec3 here = (flw_view * vec4(flw_vertexPos.xyz, 1.0)).xyz;
			    for (int i = 0; i < hearthAndHeritage_count.x; ++i) {
			        vec4 center = hearthAndHeritage_boxes[3 * i];
			        vec3 forward = hearthAndHeritage_boxes[3 * i + 1].xyz;
			        vec3 right = hearthAndHeritage_boxes[3 * i + 2].xyz;
			        vec3 there = here - center.xyz;
			        vec3 along = abs(vec3(dot(there, forward), dot(there, right), dot(there, cross(right, forward))));
			        if (max(along.x, max(along.y, along.z)) <= center.w) {
			            return frozen;
			        }
			    }
			    return color;
			}
			""";

	private FlywheelTextures() {
	}

	/** Adds the frozen textures to the shader that everything is drawn with. */
	public static String shader(String source) {
		if (!source.contains(MAIN) || !source.contains(SAMPLE)) {
			if (source.contains("flw_sampleColor =")) {
				LOGGER.warn("Flywheel's shader has changed, so animated textures of contraptions will not freeze");
			}
			return source;
		}
		return source.replace(MAIN, ADDITION + MAIN).replace(SAMPLE, "flw_sampleColor = hearthAndHeritage_sample();");
	}

	/** While the program is in use. */
	public static void linked(GlProgram program) {
		program.setSamplerBinding("hearthAndHeritage_frozenTex", UNIT);
		program.setUniformBlockBinding("hearthAndHeritage_FrozenBoxes", BLOCK_INDEX);
	}

	/** Before something with this texture is drawn. */
	public static void bind(GpuTextureView texture, GlSampler sampler) {
		GL33C.glBindBufferBase(GL33C.GL_UNIFORM_BUFFER, BLOCK_INDEX, ((GlBufferAccessor) FrozenTerrain.boxes()).getHandle());
		if (!ClientFreeze.isActive()) {
			return;
		}
		GpuTextureView frozen = FrozenTextures.frozen(texture);
		UNIT.makeActive();
		GlStateManager._bindTexture(((GlTexture) frozen.texture()).glId());
		GL33C.glBindSampler(UNIT.number, sampler.getId());
		GlStateManager._texParameter(GL33C.GL_TEXTURE_2D, GL33C.GL_TEXTURE_BASE_LEVEL, frozen.baseMipLevel());
		GlStateManager._texParameter(GL33C.GL_TEXTURE_2D, GL33C.GL_TEXTURE_MAX_LEVEL, frozen.baseMipLevel() + frozen.mipLevels() - 1);
		Samplers.DIFFUSE.makeActive();
	}
}
