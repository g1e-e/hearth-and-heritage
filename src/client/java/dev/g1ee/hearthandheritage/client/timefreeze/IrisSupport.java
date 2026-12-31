package dev.g1ee.hearthandheritage.client.timefreeze;

import net.irisshaders.iris.api.v0.IrisApi;
import net.irisshaders.iris.uniforms.SystemTimeUniforms;

/** What needs Iris itself. Only loaded when it is there. */
final class IrisSupport {
	private IrisSupport() {
	}

	static boolean shadersOn() {
		return IrisApi.getInstance().isShaderPackInUse();
	}

	/** In seconds, as the shaders of a pack see it. */
	static float time() {
		return SystemTimeUniforms.TIMER.getFrameTimeCounter();
	}
}
