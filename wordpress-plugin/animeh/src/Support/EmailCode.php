<?php
/**
 * The arithmetic of an emailed verification code, kept free of WordPress.
 *
 * Everything that decides whether a code is right, spent, expired or may be
 * sent again lives here so it can be tested without a database. The state is
 * a plain array that the caller stores (as user meta); this class never reads
 * or writes it anywhere itself.
 *
 * The code is never stored, only an HMAC of it keyed by a site secret and the
 * account: a leaked usermeta table does not hand out six-digit codes, and a
 * hash from one account is useless against another.
 *
 * @package Animeh
 */

declare( strict_types = 1 );

namespace Animeh\Support;

/**
 * Verification code state transitions.
 */
final class EmailCode {

	/** Digits in a code. */
	public const LENGTH = 6;

	/** How long a code stays valid. */
	public const TTL = 1800;

	/** Wrong guesses before a code is thrown away. */
	public const MAX_ATTEMPTS = 5;

	/** Minimum gap between two sends. */
	public const COOLDOWN = 60;

	/** Sends allowed in any rolling hour. */
	public const MAX_SENDS_PER_HOUR = 5;

	/**
	 * A fresh code: uniformly random, leading zeros kept.
	 */
	public static function generate(): string {
		return str_pad( (string) random_int( 0, ( 10 ** self::LENGTH ) - 1 ), self::LENGTH, '0', STR_PAD_LEFT );
	}

	/**
	 * Digits only, so "482 915" and "482-915" pasted from a mail client count.
	 *
	 * @param string $input What the user typed.
	 */
	public static function normalise( string $input ): string {
		return (string) preg_replace( '/\D+/', '', $input );
	}

	/**
	 * The stored form of a code.
	 *
	 * @param string $code    Code.
	 * @param string $secret  Site secret.
	 * @param int    $user_id Account the code belongs to.
	 */
	public static function hash( string $code, string $secret, int $user_id ): string {
		return hash_hmac( 'sha256', $user_id . '|' . $code, $secret );
	}

	/**
	 * Seconds until another code may be sent; 0 when one may go now.
	 *
	 * @param array<string, mixed> $state Stored state (may be empty).
	 * @param int                  $now   Current time.
	 */
	public static function wait_before_send( array $state, int $now ): int {
		$sends = self::recent_sends( $state, $now );

		if ( array() === $sends ) {
			return 0;
		}

		$last     = max( $sends );
		$cooldown = max( 0, $last + self::COOLDOWN - $now );

		if ( count( $sends ) >= self::MAX_SENDS_PER_HOUR ) {
			$hourly = max( 0, min( $sends ) + 3600 - $now );
			return max( $cooldown, $hourly );
		}

		return $cooldown;
	}

	/**
	 * State after a new code is issued.
	 *
	 * @param array<string, mixed> $state   Previous state (may be empty).
	 * @param string               $code    The new code.
	 * @param string               $secret  Site secret.
	 * @param int                  $user_id Account.
	 * @param int                  $now     Current time.
	 * @return array<string, mixed>
	 */
	public static function issue( array $state, string $code, string $secret, int $user_id, int $now ): array {
		$sends   = self::recent_sends( $state, $now );
		$sends[] = $now;

		return array(
			'hash'     => self::hash( $code, $secret, $user_id ),
			'expires'  => $now + self::TTL,
			'attempts' => 0,
			'sends'    => array_values( $sends ),
		);
	}

	/**
	 * Whether a usable code is outstanding, so a sign-in need not send another.
	 *
	 * @param array<string, mixed> $state State.
	 * @param int                  $now   Current time.
	 */
	public static function has_live_code( array $state, int $now ): bool {
		return '' !== (string) ( $state['hash'] ?? '' )
			&& (int) ( $state['expires'] ?? 0 ) > $now
			&& (int) ( $state['attempts'] ?? 0 ) < self::MAX_ATTEMPTS;
	}

	/**
	 * Check a guess.
	 *
	 * Result is one of `ok`, `wrong`, `expired`, `locked` or `none`. The state
	 * that comes back is what must be stored: a wrong guess counts, a right one
	 * clears the code so it cannot be replayed.
	 *
	 * @param array<string, mixed> $state   State.
	 * @param string               $guess   What the user typed.
	 * @param string               $secret  Site secret.
	 * @param int                  $user_id Account.
	 * @param int                  $now     Current time.
	 * @return array{result: string, state: array<string, mixed>, attempts_left: int}
	 */
	public static function check( array $state, string $guess, string $secret, int $user_id, int $now ): array {
		$hash = (string) ( $state['hash'] ?? '' );

		if ( '' === $hash ) {
			return array( 'result' => 'none', 'state' => $state, 'attempts_left' => 0 );
		}

		$attempts = (int) ( $state['attempts'] ?? 0 );
		if ( $attempts >= self::MAX_ATTEMPTS ) {
			return array( 'result' => 'locked', 'state' => $state, 'attempts_left' => 0 );
		}

		if ( (int) ( $state['expires'] ?? 0 ) <= $now ) {
			return array( 'result' => 'expired', 'state' => $state, 'attempts_left' => 0 );
		}

		$guess = self::normalise( $guess );

		if ( strlen( $guess ) === self::LENGTH && hash_equals( $hash, self::hash( $guess, $secret, $user_id ) ) ) {
			// The send history stays so the hourly limit still holds if the
			// address is changed and verified again straight away.
			return array(
				'result'        => 'ok',
				'state'         => array( 'sends' => self::recent_sends( $state, $now ) ),
				'attempts_left' => 0,
			);
		}

		$state['attempts'] = $attempts + 1;
		$left              = self::MAX_ATTEMPTS - $state['attempts'];

		return array(
			'result'        => $left > 0 ? 'wrong' : 'locked',
			'state'         => $state,
			'attempts_left' => max( 0, $left ),
		);
	}

	/**
	 * An address with most of the local part hidden, for "we sent it to …".
	 *
	 * Enough for the owner to recognise it, not enough to read it off the
	 * screen of someone else's phone.
	 *
	 * @param string $email Address.
	 */
	public static function mask( string $email ): string {
		$at = strrpos( $email, '@' );
		if ( false === $at || 0 === $at ) {
			return '';
		}

		$local  = substr( $email, 0, $at );
		$domain = substr( $email, $at + 1 );
		$length = strlen( $local );

		if ( $length <= 2 ) {
			$shown = substr( $local, 0, 1 ) . '•';
		} elseif ( $length <= 4 ) {
			$shown = substr( $local, 0, 1 ) . str_repeat( '•', $length - 2 ) . substr( $local, -1 );
		} else {
			$shown = substr( $local, 0, 2 ) . str_repeat( '•', min( 6, $length - 4 ) ) . substr( $local, -2 );
		}

		return $shown . '@' . $domain;
	}

	/**
	 * Send times inside the last hour.
	 *
	 * @param array<string, mixed> $state State.
	 * @param int                  $now   Current time.
	 * @return array<int, int>
	 */
	private static function recent_sends( array $state, int $now ): array {
		$sends = is_array( $state['sends'] ?? null ) ? $state['sends'] : array();

		return array_values(
			array_filter(
				array_map( 'intval', $sends ),
				static fn ( int $at ): bool => $at > $now - 3600 && $at <= $now
			)
		);
	}
}
