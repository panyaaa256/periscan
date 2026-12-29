package com.panyaaa256.periscan.render;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.renderpearl.api.pipeline.BlendFunction;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.panyaaa256.periscan.PeriScan;
import com.panyaaa256.periscan.integration.iris.IrisIntegration;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.rendertype.RenderType;

/**
 * How highlights are drawn: translucent faces and lines, visible through
 * terrain (depth test always passes).
 */
final class HighlightRenderTypes {
	private static final RenderPipeline FILL_PIPELINE = pipeline("pipeline/highlight_fill", false);
	private static final RenderPipeline LINE_PIPELINE = pipeline("pipeline/highlight_lines", true);

	static final RenderType FILL_TYPE = renderType("periscan_highlight_fill", FILL_PIPELINE);
	static final RenderType LINE_TYPE = renderType("periscan_highlight_lines", LINE_PIPELINE);

	private HighlightRenderTypes() {
	}

	/** Registers the render types with Iris. Call once, when the mod starts. */
	static void init() {
		// Iris only draws pipelines it can map to a shader-pack program; without
		// this the highlights are invisible whenever a shader pack is active.
		IrisIntegration.assignBasicPipeline(FILL_PIPELINE);
		IrisIntegration.assignBasicPipeline(LINE_PIPELINE);
	}

	/**
	 * Translucent position+color pipeline that draws through terrain. The
	 * position_color shader applies no fog, so highlights beyond the render
	 * distance keep their color (vanilla's line shader would fade them to fog).
	 */
	private static RenderPipeline pipeline(String path, boolean lines) {
		RenderPipeline.Builder builder = RenderPipeline.builder(RenderPipelines.MATRICES_FOG_SNIPPET)
				.withLocation(PeriScan.id(path))
				.withVertexShader("core/position_color")
				.withFragmentShader("core/position_color")
				.withCull(false);
		// 26.1 grouped blending and depth settings into target/stencil states.
		//? if >=26.1 {
		builder.withColorTargetState(new com.mojang.renderpearl.api.pipeline.ColorTargetState(BlendFunction.TRANSLUCENT))
				.withDepthStencilState(new com.mojang.renderpearl.api.pipeline.DepthStencilState(
						com.mojang.renderpearl.api.pipeline.CompareOp.ALWAYS_PASS, false));
		//?} else {
		/*builder.withBlend(BlendFunction.TRANSLUCENT)
				.withDepthTestFunction(com.mojang.blaze3d.platform.DepthTestFunction.NO_DEPTH_TEST)
				.withDepthWrite(false);
		*///?}
		// 26.2 split the vertex format into a vertex binding and a primitive topology.
		//? if >=26.2 {
		builder.withVertexBinding(0, DefaultVertexFormat.POSITION_COLOR)
				.withPrimitiveTopology(lines
						? com.mojang.renderpearl.api.pipeline.PrimitiveTopology.DEBUG_LINES
						: com.mojang.renderpearl.api.pipeline.PrimitiveTopology.QUADS);
		//?} else {
		/*builder.withVertexFormat(DefaultVertexFormat.POSITION_COLOR, lines
				? com.mojang.blaze3d.vertex.VertexFormat.Mode.DEBUG_LINES
				: com.mojang.blaze3d.vertex.VertexFormat.Mode.QUADS);
		*///?}
		return RenderPipelines.register(builder.build());
	}

	private static RenderType renderType(String name, RenderPipeline pipeline) {
		// 1.21.11 replaced RenderType's composite state with RenderSetup. On
		// 1.21.x the geometry goes through a shared BufferSource, whose default
		// buffer is too small for large scans.
		//? if >=26.1 {
		return RenderType.create(name, net.minecraft.client.renderer.rendertype.RenderSetup.builder(pipeline)
				.createRenderSetup());
		//?} elif >=1.21.11 {
		/*return RenderType.create(name, net.minecraft.client.renderer.rendertype.RenderSetup.builder(pipeline)
				.bufferSize(1 << 20).createRenderSetup());
		*///?} else {
		/*return RenderType.create(name, 1 << 20, pipeline, RenderType.CompositeState.builder().createCompositeState(false));
		*///?}
	}
}
