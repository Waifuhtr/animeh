<?php
/**
 * Fetching missing subtitle fonts from Google Fonts and Font Squirrel.
 *
 * @package Animeh
 */

declare(strict_types=1);

namespace Animeh\Storage;

use Animeh\Support\FontFile;
use Animeh\Support\FontMatch;
use Animeh\Support\GoogleFontsMeta;

/**
 * Looks a family up in the Google Fonts repository and stores it.
 *
 * Only an exact family match is accepted: the repository's own name for the
 * family must be the name the subtitle asked for. A similar-looking family is
 * not a substitute — it would silently move every line the typesetter placed —
 * so anything that is not exactly there stays on the missing list for an
 * administrator to upload.
 *
 * The addresses are fixed here and built from a slug of letters and digits;
 * nothing a client sends becomes part of a URL.
 */
final class FontFetcher {

	/**
	 * Repository root.
	 */
	private const BASE = 'https://raw.githubusercontent.com/google/fonts/main/';

	/**
	 * Font Squirrel, the second source.
	 */
	private const SQUIRREL = 'https://www.fontsquirrel.com/';

	/**
	 * How long a family known not to be there is not asked about again.
	 */
	private const MISS_TTL = 3 * DAY_IN_SECONDS;

	/**
	 * Whether automatic fetching is on. A filter, so a site can turn it off.
	 */
	public static function enabled(): bool {
		return (bool) apply_filters( 'animeh_font_autofetch', true );
	}

	/**
	 * Fetch one family.
	 *
	 * @param string $family  Family name as the subtitle wrote it.
	 * @param int    $user_id User the stored font is recorded against.
	 * @return array{status: string, family: string, font?: array<string, mixed>, message?: string}
	 *   status is `fetched`, `missing` (not in the repository) or `error`
	 *   (the repository could not be asked; worth trying again later).
	 */
	public static function fetch( string $family, int $user_id ): array {
		$family = trim( $family );

		if ( '' === GoogleFontsMeta::slug( $family ) ) {
			return array( 'status' => 'missing', 'family' => $family );
		}

		$miss_key = 'animeh_gf_miss_' . md5( FontFile::key( $family ) );
		if ( false !== get_transient( $miss_key ) ) {
			return array( 'status' => 'missing', 'family' => $family );
		}

		$google = self::from_google( $family, $user_id );
		if ( 'fetched' === $google['status'] ) {
			return $google;
		}

		$squirrel = self::from_squirrel( $family, $user_id );
		if ( 'fetched' === $squirrel['status'] ) {
			return $squirrel;
		}

		// Only remembered as missing when both sources answered "not here";
		// a source that could not be reached is worth asking again.
		if ( 'missing' === $google['status'] && 'missing' === $squirrel['status'] ) {
			set_transient( $miss_key, 1, self::MISS_TTL );
			return array( 'status' => 'missing', 'family' => $family );
		}

		return 'error' === $google['status'] ? $google : $squirrel;
	}

	/**
	 * Look the family up in the Google Fonts repository.
	 *
	 * @param string $family  Family.
	 * @param int    $user_id User.
	 * @return array{status: string, family: string, font?: array<string, mixed>, message?: string, source?: string}
	 */
	private static function from_google( string $family, int $user_id ): array {
		$slug             = GoogleFontsMeta::slug( $family );
		$transport_failed = false;

		foreach ( GoogleFontsMeta::LICENSE_DIRS as $dir ) {
			$response = wp_remote_get(
				self::BASE . $dir . '/' . $slug . '/METADATA.pb',
				array(
					'timeout'             => 8,
					'redirection'         => 0,
					'limit_response_size' => 256 * 1024,
				)
			);

			if ( is_wp_error( $response ) ) {
				$transport_failed = true;
				continue;
			}

			$code = (int) wp_remote_retrieve_response_code( $response );
			if ( 404 === $code ) {
				continue;
			}
			if ( 200 !== $code ) {
				$transport_failed = true;
				continue;
			}

			$meta = GoogleFontsMeta::parse( (string) wp_remote_retrieve_body( $response ) );

			// The slug folds case, spaces and punctuation together, so two
			// different families can share one. Only the repository's own
			// name decides.
			if ( FontFile::key( $meta['name'] ) !== FontFile::key( $family ) ) {
				continue;
			}

			$filename = GoogleFontsMeta::regular_file( $meta['fonts'] );
			if ( null === $filename ) {
				continue;
			}

			return self::download( $family, $dir, $slug, $filename, $user_id );
		}

		if ( $transport_failed ) {
			return array(
				'status'  => 'error',
				'family'  => $family,
				'message' => __( 'Google Fonts\'a ulaşılamadı.', 'animeh' ),
			);
		}

		return array( 'status' => 'missing', 'family' => $family );
	}

	/**
	 * Look the family up on Font Squirrel.
	 *
	 * Font Squirrel lists only fonts licensed free for commercial use, and
	 * publishes an API for exactly this: the family list, and a zip per
	 * family. The list is fetched once and kept for a week.
	 *
	 * @param string $family  Family.
	 * @param int    $user_id User.
	 * @return array{status: string, family: string, font?: array<string, mixed>, message?: string, source?: string}
	 */
	private static function from_squirrel( string $family, int $user_id ): array {
		if ( ! class_exists( 'ZipArchive' ) ) {
			return array( 'status' => 'missing', 'family' => $family );
		}

		$index = self::squirrel_index();
		if ( null === $index ) {
			return array(
				'status'  => 'error',
				'family'  => $family,
				'message' => __( 'Font Squirrel\'a ulaşılamadı.', 'animeh' ),
			);
		}

		$urlname = $index[ FontFile::key( $family ) ] ?? '';
		if ( '' === $urlname || ! preg_match( '/^[A-Za-z0-9\-_]+$/', $urlname ) ) {
			return array( 'status' => 'missing', 'family' => $family );
		}

		$response = wp_remote_get(
			self::SQUIRREL . 'fonts/download/' . $urlname,
			array(
				'timeout'             => 30,
				// The zip comes back as the body of a redirect to the
				// foundry's own page; following it would fetch that page.
				'redirection'         => 0,
				'limit_response_size' => FontFile::MAX_BYTES,
			)
		);

		$zip = is_wp_error( $response ) ? '' : (string) wp_remote_retrieve_body( $response );
		if ( ! str_starts_with( $zip, "PK\x03\x04" ) ) {
			// Some families are only offered on the foundry's own site.
			return array( 'status' => 'missing', 'family' => $family );
		}

		$bytes = self::pick_from_zip( $zip, $family );
		if ( null === $bytes ) {
			return array( 'status' => 'missing', 'family' => $family );
		}

		$stored = FontRepository::store_bytes( $bytes['bytes'], $bytes['name'], $user_id );
		if ( is_wp_error( $stored ) ) {
			return array(
				'status'  => 'error',
				'family'  => $family,
				'message' => $stored->get_error_message(),
			);
		}

		return array(
			'status' => 'fetched',
			'family' => $family,
			'font'   => $stored,
			'source' => 'fontsquirrel',
		);
	}

	/**
	 * Font Squirrel's families, keyed by normalised family name.
	 *
	 * @return array<string, string>|null Key → urlname, or null when the
	 *   list could not be fetched.
	 */
	private static function squirrel_index(): ?array {
		$cached = get_transient( 'animeh_fsq_index' );
		if ( is_array( $cached ) && array() !== $cached ) {
			return $cached;
		}

		$response = wp_remote_get(
			self::SQUIRREL . 'api/fontlist/all',
			array(
				'timeout'             => 15,
				'redirection'         => 0,
				'limit_response_size' => 4 * 1024 * 1024,
			)
		);
		if ( is_wp_error( $response ) || 200 !== (int) wp_remote_retrieve_response_code( $response ) ) {
			return null;
		}

		$list = json_decode( (string) wp_remote_retrieve_body( $response ), true );
		if ( ! is_array( $list ) ) {
			return null;
		}

		$index = array();
		foreach ( $list as $entry ) {
			if ( ! is_array( $entry ) ) {
				continue;
			}
			$name    = (string) ( $entry['family_name'] ?? '' );
			$urlname = (string) ( $entry['family_urlname'] ?? '' );
			if ( '' !== $name && '' !== $urlname ) {
				$index[ FontFile::key( $name ) ] = $urlname;
			}
		}

		if ( array() !== $index ) {
			set_transient( 'animeh_fsq_index', $index, 7 * DAY_IN_SECONDS );
		}

		return $index;
	}

	/**
	 * The face of the family to keep out of a downloaded zip.
	 *
	 * Read in memory, never extracted: no name inside the archive touches the
	 * disk. The file must name itself the family asked for; of those, the
	 * regular face, else the shortest name.
	 *
	 * @param string $zip    Archive bytes.
	 * @param string $family Family.
	 * @return array{name: string, bytes: string}|null
	 */
	public static function pick_from_zip( string $zip, string $family ): ?array {
		$path = tempnam( sys_get_temp_dir(), 'animeh-fsq' );
		if ( false === $path ) {
			return null;
		}

		$best  = null;
		$score = PHP_INT_MAX;

		try {
			file_put_contents( $path, $zip ); // phpcs:ignore WordPress.WP.AlternativeFunctions
			$archive = new \ZipArchive();
			if ( true !== $archive->open( $path ) ) {
				return null;
			}

			$count = min( $archive->numFiles, 60 );
			for ( $i = 0; $i < $count; $i++ ) {
				$stat = $archive->statIndex( $i );
				if ( ! is_array( $stat ) ) {
					continue;
				}
				$name = basename( (string) $stat['name'] );
				if ( ! preg_match( '/\.(ttf|otf)$/i', $name ) || (int) $stat['size'] > FontFile::MAX_BYTES ) {
					continue;
				}

				$bytes = $archive->getFromIndex( $i );
				$font  = false === $bytes ? null : FontFile::from_string( $bytes );
				if ( null === $font || null === FontMatch::best( $family, array( array( 'family' => $font->family() ) ) ) ) {
					continue;
				}

				$rank = strlen( $name ) + ( preg_match( '/regular/i', $name ) ? 0 : ( preg_match( '/book|normal|roman/i', $name ) ? 50 : 100 ) )
					+ ( preg_match( '/italic|oblique|bold|light|thin|black|heavy/i', $name ) ? 200 : 0 );
				if ( $rank < $score ) {
					$score = $rank;
					$best  = array(
						'name'  => $name,
						'bytes' => $bytes,
					);
				}
			}
			$archive->close();
		} finally {
			@unlink( $path ); // phpcs:ignore WordPress.PHP.NoSilencedErrors, WordPress.WP.AlternativeFunctions
		}

		return $best;
	}

	/**
	 * Forget that families were not found, so the next attempt asks again.
	 *
	 * @param string[] $families Families.
	 */
	public static function forget_misses( array $families ): void {
		foreach ( $families as $family ) {
			delete_transient( 'animeh_gf_miss_' . md5( FontFile::key( (string) $family ) ) );
		}
	}

	/**
	 * Download and store one file.
	 *
	 * @param string $family   Family asked for.
	 * @param string $dir      Licence folder.
	 * @param string $slug     Family folder.
	 * @param string $filename File in that folder.
	 * @param int    $user_id  User.
	 * @return array{status: string, family: string, font?: array<string, mixed>, message?: string}
	 */
	private static function download( string $family, string $dir, string $slug, string $filename, int $user_id ): array {
		$response = wp_remote_get(
			self::BASE . $dir . '/' . $slug . '/' . rawurlencode( $filename ),
			array(
				'timeout'             => 30,
				'redirection'         => 0,
				'limit_response_size' => FontFile::MAX_BYTES,
			)
		);

		if ( is_wp_error( $response ) || 200 !== (int) wp_remote_retrieve_response_code( $response ) ) {
			return array(
				'status'  => 'error',
				'family'  => $family,
				'message' => __( 'Font dosyası indirilemedi.', 'animeh' ),
			);
		}

		$bytes = (string) wp_remote_retrieve_body( $response );

		// The file has to name itself the way the subtitle asked; the
		// repository's metadata is not the last word on what is inside it.
		$font = FontFile::from_string( $bytes );
		if ( null === $font || null === FontMatch::best( $family, array( array( 'family' => $font->family() ) ) ) ) {
			return array(
				'status'  => 'error',
				'family'  => $family,
				'message' => __( 'İndirilen fontun adı istenen aileyle eşleşmedi.', 'animeh' ),
			);
		}

		$stored = FontRepository::store_bytes( $bytes, $filename, $user_id );

		if ( is_wp_error( $stored ) ) {
			return array(
				'status'  => 'error',
				'family'  => $family,
				'message' => $stored->get_error_message(),
			);
		}

		return array(
			'status' => 'fetched',
			'family' => $family,
			'font'   => $stored,
			'source' => 'google',
		);
	}
}
