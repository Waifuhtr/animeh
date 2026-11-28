<?php
/**
 * Getting a subtitle's fonts onto the server when the subtitle is added.
 *
 * @package Animeh
 */

declare(strict_types=1);

namespace Animeh\Storage;

use Animeh\Support\AssScript;

/**
 * Reads the fonts an ASS script needs and gets as many of them as it can.
 *
 * In order, for every family the script names:
 *
 *   1. already in the library — nothing to do
 *   2. carried inside the script's own [Fonts] section — stored
 *   3. exactly that family on Google Fonts — fetched and stored
 *   4. otherwise — put on the missing list straight away
 *
 * Before this, a missing font was only discovered when somebody played the
 * episode; now the administrator who added the subtitle sees it at once.
 */
final class SubtitleFonts {

	/**
	 * Most seconds spent fetching for one subtitle. What is left over goes on
	 * the missing list, and the fonts screen can fetch it later.
	 */
	private const BUDGET_SECONDS = 25;

	/**
	 * Largest subtitle read.
	 */
	public const MAX_SCRIPT_BYTES = 20 * 1024 * 1024;

	/**
	 * Process a script.
	 *
	 * @param string $content Script contents.
	 * @param int    $user_id User the stored fonts are recorded against.
	 * @return array{families: string[], present: string[], embedded: string[], fetched: string[], missing: string[]}
	 */
	public static function process( string $content, int $user_id ): array {
		$report = array(
			'families' => AssScript::font_families( $content ),
			'present'  => array(),
			'embedded' => array(),
			'fetched'  => array(),
			'missing'  => array(),
		);

		if ( array() === $report['families'] ) {
			return $report;
		}

		// The script's own fonts first: they are the faces it was typeset
		// with, so they beat anything fetched under the same name.
		foreach ( AssScript::embedded_fonts( $content ) as $embedded ) {
			$stored = FontRepository::store_bytes( $embedded['bytes'], $embedded['name'], $user_id );
			if ( ! is_wp_error( $stored ) ) {
				$report['embedded'][] = (string) $stored['family'];
			}
		}

		$deadline = microtime( true ) + self::BUDGET_SECONDS;
		$fetch    = FontFetcher::enabled();

		foreach ( $report['families'] as $family ) {
			if ( null !== FontRepository::resolve( $family ) ) {
				$report['present'][] = $family;
				continue;
			}

			if ( $fetch && microtime( true ) < $deadline ) {
				$result = FontFetcher::fetch( $family, $user_id );
				if ( 'fetched' === $result['status'] ) {
					$report['fetched'][] = $family;
					continue;
				}
			}

			$report['missing'][] = $family;
		}

		// A script can carry the same file twice; the library already
		// de-duplicates by hash, the report should too.
		$report['embedded'] = array_values( array_unique( $report['embedded'] ) );

		if ( array() !== $report['missing'] ) {
			WantedFonts::report( $report['missing'] );
		}

		return $report;
	}

	/**
	 * Try Google Fonts again for every family on the missing list.
	 *
	 * @param int $user_id User.
	 * @return array{fetched: string[], missing: string[], failed: string[]}
	 */
	public static function fetch_wanted( int $user_id ): array {
		$result = array(
			'fetched' => array(),
			'missing' => array(),
			'failed'  => array(),
		);

		$families = array_map( static fn( array $row ): string => (string) $row['family'], WantedFonts::all() );

		// Asked for by hand: a family missing three days ago may have been
		// added to the repository since.
		FontFetcher::forget_misses( $families );

		$deadline = microtime( true ) + self::BUDGET_SECONDS;

		foreach ( $families as $family ) {
			if ( microtime( true ) >= $deadline ) {
				$result['failed'][] = $family;
				continue;
			}

			$fetched = FontFetcher::fetch( $family, $user_id );
			if ( 'fetched' === $fetched['status'] ) {
				$result['fetched'][] = $family;
			} elseif ( 'missing' === $fetched['status'] ) {
				$result['missing'][] = $family;
			} else {
				$result['failed'][] = $family;
			}
		}

		return $result;
	}
}
