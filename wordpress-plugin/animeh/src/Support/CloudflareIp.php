<?php
/**
 * Whether an address belongs to Cloudflare.
 *
 * Used for one decision only: whether a `CF-Connecting-IP` header may be
 * believed. A request that did not arrive from Cloudflare's network set that
 * header itself, and trusting it would hand the caller a fresh identity per
 * request against the sign-in limit. Even from Cloudflare, the header is only
 * used together with the operator's proxy key (see Rest/WebSite) — anybody can
 * run a Worker, and a Worker's requests come from these same ranges.
 *
 * The list is Cloudflare's published one (https://www.cloudflare.com/ips/),
 * fetched 2026-11-29.
 *
 * WordPress-free on purpose, so tests/run.php can exercise it.
 *
 * @package Animeh
 */

declare( strict_types = 1 );

namespace Animeh\Support;

final class CloudflareIp {

	/**
	 * Cloudflare's ranges.
	 *
	 * @var array<int, string>
	 */
	public const RANGES = array(
		'173.245.48.0/20',
		'103.21.244.0/22',
		'103.22.200.0/22',
		'103.31.4.0/22',
		'141.101.64.0/18',
		'108.162.192.0/18',
		'190.93.240.0/20',
		'188.114.96.0/20',
		'197.234.240.0/22',
		'198.41.128.0/17',
		'162.158.0.0/15',
		'104.16.0.0/13',
		'104.24.0.0/14',
		'172.64.0.0/13',
		'131.0.72.0/22',
		'2400:cb00::/32',
		'2606:4700::/32',
		'2803:f800::/32',
		'2405:b500::/32',
		'2405:8100::/32',
		'2a06:98c0::/29',
		'2c0f:f248::/32',
	);

	/**
	 * Whether the address falls in one of the ranges.
	 *
	 * @param string             $ip     Address, v4 or v6.
	 * @param array<int, string> $ranges CIDR list; Cloudflare's by default.
	 */
	public static function contains( string $ip, array $ranges = self::RANGES ): bool {
		$packed = @inet_pton( trim( $ip ) ); // phpcs:ignore WordPress.PHP.NoSilencedErrors.Discouraged -- invalid input is an answer, not an error.
		if ( false === $packed ) {
			return false;
		}

		foreach ( $ranges as $range ) {
			if ( self::in_range( $packed, $range ) ) {
				return true;
			}
		}

		return false;
	}

	/**
	 * Whether an address is a valid public client address to record.
	 *
	 * @param string $ip Candidate.
	 */
	public static function valid( string $ip ): bool {
		return false !== filter_var( trim( $ip ), FILTER_VALIDATE_IP );
	}

	/**
	 * One CIDR test on packed addresses.
	 *
	 * @param string $packed Packed address.
	 * @param string $range  CIDR.
	 */
	private static function in_range( string $packed, string $range ): bool {
		$parts = explode( '/', $range, 2 );
		$net   = @inet_pton( $parts[0] ); // phpcs:ignore WordPress.PHP.NoSilencedErrors.Discouraged
		if ( false === $net || strlen( $net ) !== strlen( $packed ) ) {
			return false;
		}

		$bits  = isset( $parts[1] ) ? (int) $parts[1] : strlen( $net ) * 8;
		$bytes = intdiv( $bits, 8 );
		$rest  = $bits % 8;

		if ( 0 !== strncmp( $packed, $net, $bytes ) ) {
			return false;
		}

		if ( 0 === $rest ) {
			return true;
		}

		$mask = ( 0xff << ( 8 - $rest ) ) & 0xff;

		return ( ord( $packed[ $bytes ] ) & $mask ) === ( ord( $net[ $bytes ] ) & $mask );
	}
}
