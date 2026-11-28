<?php
/**
 * How bright a picture is, roughly.
 *
 * Exists for one complaint: sound pages and the spinning disc in the feed
 * showing a black square. A sound's picture is the cover of the video it came
 * from, and a cover taken a second into a phone recording is often a black
 * fade-in — or, for 10-bit HEVC, a frame the phone's decoder returned black.
 *
 * Scaled down to a tiny thumbnail first, so a full-size JPEG costs about the
 * same as a small one; only GD is needed.
 *
 * @package Animeh
 */

declare( strict_types = 1 );

namespace Animeh\Support;

/**
 * Average luma of an image.
 */
final class ImageBrightness {

	/** Below this average (0–255) a picture reads as black. */
	public const DARK_THRESHOLD = 24.0;

	/** Side of the sampled thumbnail. */
	private const SAMPLE = 24;

	/**
	 * Whether brightness can be measured on this server.
	 */
	public static function available(): bool {
		return function_exists( 'imagecreatefromstring' ) && function_exists( 'imagecopyresampled' );
	}

	/**
	 * Mean luma, 0 (black) to 255 (white); null for bytes that are not an image.
	 *
	 * @param string $bytes Encoded image.
	 */
	public static function luma( string $bytes ): ?float {
		if ( '' === $bytes || ! self::available() ) {
			return null;
		}

		$source = @imagecreatefromstring( $bytes ); // phpcs:ignore WordPress.PHP.NoSilencedErrors
		if ( false === $source ) {
			return null;
		}

		$width  = imagesx( $source );
		$height = imagesy( $source );

		if ( $width <= 0 || $height <= 0 ) {
			imagedestroy( $source );
			return null;
		}

		$sample = imagecreatetruecolor( self::SAMPLE, self::SAMPLE );
		imagecopyresampled( $sample, $source, 0, 0, 0, 0, self::SAMPLE, self::SAMPLE, $width, $height );
		imagedestroy( $source );

		$sum = 0.0;
		for ( $y = 0; $y < self::SAMPLE; $y++ ) {
			for ( $x = 0; $x < self::SAMPLE; $x++ ) {
				$rgb  = imagecolorat( $sample, $x, $y );
				$sum += 0.2126 * ( ( $rgb >> 16 ) & 0xFF ) + 0.7152 * ( ( $rgb >> 8 ) & 0xFF ) + 0.0722 * ( $rgb & 0xFF );
			}
		}
		imagedestroy( $sample );

		return $sum / ( self::SAMPLE * self::SAMPLE );
	}

	/**
	 * Whether a picture would show as (nearly) black.
	 *
	 * Unknown counts as not dark: a picture that cannot be read is no reason
	 * to go looking for another, and the caller's fallback is the same one.
	 *
	 * @param string $bytes Encoded image.
	 */
	public static function is_dark( string $bytes ): bool {
		$luma = self::luma( $bytes );

		return null !== $luma && $luma < self::DARK_THRESHOLD;
	}
}
