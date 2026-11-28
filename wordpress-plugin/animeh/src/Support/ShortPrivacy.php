<?php
/**
 * Who is allowed to see, comment on, stitch or download a video.
 *
 * The rules live here rather than in the queries so that the controller, the
 * repository and the tests read the same sentence: a video is open to everyone,
 * to the creator's friends — people who follow each other — or to its creator
 * alone. Rows written before these names existed (`public`, `followers`,
 * `private`) still come back from the database, so sanitize() folds them onto
 * the current values.
 *
 * @package Animeh
 */

declare( strict_types = 1 );

namespace Animeh\Support;

/**
 * Privacy values and the questions asked about them.
 */
final class ShortPrivacy {

	/**
	 * Everyone, signed in or not.
	 */
	public const EVERYONE = 'everyone';

	/**
	 * Signed-in people the creator follows back (mutual follow).
	 */
	public const FRIENDS = 'friends';

	/**
	 * Only the creator.
	 */
	public const SELF = 'self';

	/**
	 * Fold whatever came in onto one of the three values.
	 *
	 * The pre-plan names are still accepted, so a client or a row that says
	 * `public` keeps meaning everyone. Anything unrecognised is everyone: a
	 * typo must not hide a video from the person who posted it, and there was
	 * no privacy column before, so everyone is the value those rows meant.
	 *
	 * @param mixed $value Raw value.
	 */
	public static function sanitize( $value ): string {
		$value = strtolower( trim( (string) ( is_scalar( $value ) ? $value : '' ) ) );

		$legacy = array(
			'public'    => self::EVERYONE,
			'followers' => self::FRIENDS,
			'private'   => self::SELF,
		);

		if ( isset( $legacy[ $value ] ) ) {
			return $legacy[ $value ];
		}

		if ( in_array( $value, array( self::EVERYONE, self::FRIENDS, self::SELF ), true ) ) {
			return $value;
		}

		return self::EVERYONE;
	}

	/**
	 * Read a switch that arrives as 1, '1', true, 'on' or nothing at all.
	 *
	 * @param mixed $value Raw value.
	 */
	public static function flag( $value ): bool {
		if ( is_bool( $value ) ) {
			return $value;
		}

		if ( is_int( $value ) || is_float( $value ) ) {
			return 1 === (int) $value;
		}

		$value = strtolower( trim( (string) ( is_scalar( $value ) ? $value : '' ) ) );

		return in_array( $value, array( '1', 'true', 'on', 'yes' ), true );
	}

	/**
	 * May this viewer open the video at all?
	 *
	 * @param mixed $privacy   Stored value.
	 * @param int   $owner     Creator.
	 * @param int   $viewer    Viewer, 0 when signed out.
	 * @param bool  $is_friend Whether the two follow each other.
	 */
	public static function can_view( $privacy, int $owner, int $viewer, bool $is_friend ): bool {
		$privacy = self::sanitize( $privacy );

		if ( self::EVERYONE === $privacy ) {
			return true;
		}

		if ( $viewer > 0 && $owner > 0 && $viewer === $owner ) {
			return true;
		}

		if ( self::FRIENDS === $privacy ) {
			return $viewer > 0 && $is_friend;
		}

		return false;
	}

	/**
	 * Is a scheduled video due?
	 *
	 * A video with no `publish_at` is due the moment it is published, which is
	 * how every video written before scheduling existed behaves.
	 *
	 * @param string|null $publish_at Stored UTC time, or null.
	 * @param int|null    $now        Current timestamp; tests pass one.
	 */
	public static function due( ?string $publish_at, ?int $now = null ): bool {
		if ( null === $publish_at || '' === trim( $publish_at ) || '0000-00-00 00:00:00' === $publish_at ) {
			return true;
		}

		$when = strtotime( $publish_at . ' UTC' );

		if ( false === $when ) {
			// An unreadable date is not a reason to keep a video hidden from
			// the person who scheduled it.
			return true;
		}

		return $when <= ( $now ?? time() );
	}
}
