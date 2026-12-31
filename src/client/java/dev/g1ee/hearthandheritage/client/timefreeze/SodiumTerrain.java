package dev.g1ee.hearthandheritage.client.timefreeze;

import com.mojang.blaze3d.opengl.GlSampler;
import com.mojang.blaze3d.opengl.GlStateManager;
import com.mojang.blaze3d.opengl.GlTexture;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.FilterMode;
import com.mojang.blaze3d.textures.GpuTextureView;
import com.mojang.logging.LogUtils;
import dev.g1ee.hearthandheritage.compat.Compat;
import dev.g1ee.hearthandheritage.timefreeze.FreezeBox;
import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;
import org.lwjgl.opengl.GL33C;
import org.slf4j.Logger;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * {@link FrozenTerrain} for Sodium, which draws the blocks of the world with shaders of its own, or with those
 * of a shader pack when there is Iris. All of them get the same addition: inside the boxes, colors come from the
 * copy of the block textures that stands still, and a pack's waves and swaying leaves stay as they are.
 */
public final class SodiumTerrain {
	/** What a linked program calls the additions, or -1 for those it does not have. */
	public record Uniforms(int count, int boxes, int texture, int time) {
		public static Uniforms of(int program) {
			return new Uniforms(GL33C.glGetUniformLocation(program, "hearthAndHeritage_count"), GL33C.glGetUniformLocation(program, "hearthAndHeritage_boxes"),
					GL33C.glGetUniformLocation(program, "hearthAndHeritage_frozenTex"), GL33C.glGetUniformLocation(program, "hearthAndHeritage_frozenTime"));
		}
	}

	/** A program that knows them. */
	public interface Program {
		Uniforms hearthAndHeritage$uniforms();
	}

	private static final Logger LOGGER = LogUtils.getLogger();
	private static final int MAX_BOXES = 8;
	private static final Pattern HEAD = Pattern.compile("\\A(?:\\s*(?:#version|#extension|//)[^\\n]*\\n|\\s*\\n)*");
	/** Where the position of a vertex becomes known. */
	private static final Pattern VERTEX = Pattern.compile("(?<!void )\\b_vert_init\\(\\)\\s*;");
	private static final Pattern TIME = Pattern.compile("(?<!uniform float )\\bframeTimeCounter\\b");

	private static final String IS_FROZEN = """
			uniform int hearthAndHeritage_count;
			uniform vec4 hearthAndHeritage_boxes[24]; // center and half an edge, forward, right
			uniform float hearthAndHeritage_frozenTime;
			bool hearthAndHeritage_isFrozen() {
			    for (int i = 0; i < hearthAndHeritage_count; ++i) {
			        vec3 there = hearthAndHeritage_here - hearthAndHeritage_boxes[3 * i].xyz;
			        vec3 forward = hearthAndHeritage_boxes[3 * i + 1].xyz;
			        vec3 right = hearthAndHeritage_boxes[3 * i + 2].xyz;
			        vec3 along = abs(vec3(dot(there, forward), dot(there, right), dot(there, cross(right, forward))));
			        if (max(along.x, max(along.y, along.z)) <= hearthAndHeritage_boxes[3 * i].w) {
			            return true;
			        }
			    }
			    return false;
			}
			""";
	private static final String TIME_HERE = """
			uniform float frameTimeCounter;
			float hearthAndHeritage_time() {
			    return hearthAndHeritage_isFrozen() ? hearthAndHeritage_frozenTime : frameTimeCounter;
			}
			""";
	/** Both textures are always read, because what level of detail they need is only known outside of conditions. */
	private static final String SAMPLE = """
			uniform sampler2D hearthAndHeritage_frozenTex;
			vec4 hearthAndHeritage_texture(sampler2D atlas, vec2 at) {
			    vec4 color = texture(atlas, at);
			    vec4 frozen = texture(hearthAndHeritage_frozenTex, at);
			    return hearthAndHeritage_isFrozen() ? frozen : color;
			}
			vec4 hearthAndHeritage_texture(sampler2D atlas, vec2 at, float bias) {
			    vec4 color = texture(atlas, at, bias);
			    vec4 frozen = texture(hearthAndHeritage_frozenTex, at, bias);
			    return hearthAndHeritage_isFrozen() ? frozen : color;
			}
			vec4 hearthAndHeritage_textureLod(sampler2D atlas, vec2 at, float level) {
			    return hearthAndHeritage_isFrozen() ? textureLod(hearthAndHeritage_frozenTex, at, level) : textureLod(atlas, at, level);
			}
			vec4 hearthAndHeritage_textureGrad(sampler2D atlas, vec2 at, vec2 dx, vec2 dy) {
			    return hearthAndHeritage_isFrozen() ? textureGrad(hearthAndHeritage_frozenTex, at, dx, dy) : textureGrad(atlas, at, dx, dy);
			}
			vec4 hearthAndHeritage_texelFetch(sampler2D atlas, ivec2 at, int level) {
			    return hearthAndHeritage_isFrozen() ? texelFetch(hearthAndHeritage_frozenTex, at, level) : texelFetch(atlas, at, level);
			}
			""";

	private static int unit = -1;
	/** The time in a shader pack's shaders when the first box appeared. */
	private static float frozenTime = Float.NaN;

	private SodiumTerrain() {
	}

	/** Whether there is a place in this vertex shader for the addition. Without it, the fragment shader must not get it either. */
	public static boolean fits(String vertexShader) {
		boolean fits = VERTEX.matcher(vertexShader).find() && vertexShader.contains("u_RegionOffset") && vertexShader.contains("_get_draw_translation");
		if (!fits) {
			LOGGER.warn("Sodium's terrain shader has changed, so animated textures of blocks will not freeze");
		}
		return fits;
	}

	public static String vertexShader(String source) {
		String moved = VERTEX.matcher(source).replaceFirst("_vert_init(); hearthAndHeritage_here = u_RegionOffset + _get_draw_translation(_draw_id) + _vert_position;");
		return add(moved, "out vec3 hearthAndHeritage_here;\n", "");
	}

	/** With the names that the block textures go by in this shader. */
	public static String fragmentShader(String source, String atlas) {
		String sampled = Pattern.compile("\\b(texture|textureLod|textureGrad|texelFetch)\\s*\\(\\s*(" + atlas + ")\\s*,").matcher(source).replaceAll("hearthAndHeritage_$1($2,");
		return add(sampled, "in vec3 hearthAndHeritage_here;\n", SAMPLE);
	}

	private static String add(String source, String here, String more) {
		boolean timed = TIME.matcher(source).find();
		String addition = here + (timed || !more.isEmpty() ? IS_FROZEN : "") + more;
		if (timed) {
			source = TIME.matcher(source).replaceAll("hearthAndHeritage_time()").replaceAll("uniform float frameTimeCounter\\s*;", "");
			addition += TIME_HERE;
		}
		Matcher head = HEAD.matcher(source);
		int start = head.find() ? head.end() : 0;
		return source.substring(0, start) + addition + source.substring(start);
	}

	/** While the program is in use, before anything is drawn with it. */
	public static void bind(Uniforms uniforms, GpuTextureView atlas) {
		if (uniforms.count < 0 || uniforms.boxes < 0) {
			return;
		}
		List<ClientFreeze.Shown> shown = ClientFreeze.shown();
		GpuTextureView copy = shown.isEmpty() ? null : FrozenTextures.existingCopy(atlas);
		int count = copy == null ? 0 : Math.min(MAX_BOXES, shown.size());
		GL33C.glUniform1i(uniforms.count, count);
		// Even unused, it must not share a unit with a texture of another kind.
		if (uniforms.texture >= 0) {
			GL33C.glUniform1i(uniforms.texture, unit());
		}
		if (count == 0) {
			frozenTime = Float.NaN;
			return;
		}
		if (Float.isNaN(frozenTime)) {
			frozenTime = Compat.IRIS ? IrisSupport.time() : 0;
		}
		GL33C.glUniform1f(uniforms.time, frozenTime);
		Vec3 camera = Minecraft.getInstance().gameRenderer.getMainCamera().position();
		float[] boxes = new float[count * 12];
		for (int i = 0; i < count; i++) {
			FreezeBox box = shown.get(i).box();
			put(boxes, i * 12, box.center().subtract(camera), box.half());
			put(boxes, i * 12 + 4, box.forward(), 0);
			put(boxes, i * 12 + 8, box.right(), 0);
		}
		GL33C.glUniform4fv(uniforms.boxes, boxes);
		if (uniforms.texture >= 0) {
			bindTexture(copy);
		}
	}

	private static void put(float[] to, int at, Vec3 vector, double w) {
		to[at] = (float) vector.x;
		to[at + 1] = (float) vector.y;
		to[at + 2] = (float) vector.z;
		to[at + 3] = (float) w;
	}

	/** The last one, which neither the game nor a shader pack gets to. */
	private static int unit() {
		if (unit < 0) {
			unit = GL33C.glGetInteger(GL33C.GL_MAX_COMBINED_TEXTURE_IMAGE_UNITS) - 1;
		}
		return unit;
	}

	private static void bindTexture(GpuTextureView copy) {
		// Not through the game's own GlStateManager, which only keeps track of the first few units.
		GL33C.glActiveTexture(GL33C.GL_TEXTURE0 + unit());
		GL33C.glBindTexture(GL33C.GL_TEXTURE_2D, ((GlTexture) copy.texture()).glId());
		GL33C.glTexParameteri(GL33C.GL_TEXTURE_2D, GL33C.GL_TEXTURE_BASE_LEVEL, copy.baseMipLevel());
		GL33C.glTexParameteri(GL33C.GL_TEXTURE_2D, GL33C.GL_TEXTURE_MAX_LEVEL, copy.baseMipLevel() + copy.mipLevels() - 1);
		GL33C.glBindSampler(unit(), ((GlSampler) RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST, true)).getId());
		// Back to where it believes to be, whichever that was.
		GL33C.glActiveTexture(GL33C.GL_TEXTURE0);
		GlStateManager._activeTexture(GL33C.GL_TEXTURE1);
		GlStateManager._activeTexture(GL33C.GL_TEXTURE0);
	}
}
