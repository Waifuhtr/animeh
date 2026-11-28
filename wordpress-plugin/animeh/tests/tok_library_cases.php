<?php
/**
 * Unit tests for AnimehTok B6 (reports) and B7 (profile library) pure rules.
 *
 * Loaded by `tests/run.php` without WordPress.
 *
 * @package Animeh
 */

declare( strict_types = 1 );

namespace Animeh\Tests;

use Animeh\Storage\ShortsLibraryRepository;

require_once __DIR__ . '/../src/Storage/ShortsLibraryRepository.php';

describe(
	'ShortsLibraryRepository (B6/B7 pure rules)',
	static function (): void {
		it(
			'accepts the eight report reasons and rejects anything else',
			static function (): void {
				$valid = array(
					'spam',
					'nudity',
					'violence',
					'hate',
					'harassment',
					'spoiler',
					'copyright',
					'other',
				);

				foreach ( $valid as $reason ) {
					same( $reason, ShortsLibraryRepository::valid_reason( $reason ), $reason );
					same( $reason, ShortsLibraryRepository::valid_reason( '  ' . strtoupper( $reason ) . ' ' ), 'normalised ' . $reason );
				}

				foreach ( array( '', 'illegal', 'scam', 'spam!', 'unknown' ) as $bad ) {
					same( null, ShortsLibraryRepository::valid_reason( $bad ), 'reject ' . $bad );
				}
			}
		);

		it(
			'enforces 40-character UTF-8 limit on collection and playlist names',
			static function (): void {
				same( 'NAME_REQUIRED', ShortsLibraryRepository::validate_name( '' ), 'empty' );
				same( 'NAME_REQUIRED', ShortsLibraryRepository::validate_name( "   \t\n " ), 'whitespace' );
				same( '', ShortsLibraryRepository::validate_name( 'Favorilerim' ), 'short name' );

				// 40 Turkish multibyte characters (> 40 bytes, exactly 40 chars).
				$forty_tr = str_repeat( 'şğüöç', 8 );
				same( 40, mb_strlen( $forty_tr, 'UTF-8' ), 'fixture length' );
				same( '', ShortsLibraryRepository::validate_name( $forty_tr ), '40 multibyte chars allowed' );

				$forty_one = $forty_tr . 'ı';
				same( 'NAME_TOO_LONG', ShortsLibraryRepository::validate_name( $forty_one ), '41 chars rejected' );
			}
		);

		it(
			'enforces pin limit of three unless already pinned',
			static function (): void {
				same( true, ShortsLibraryRepository::can_pin( 0, false ), '0 pins' );
				same( true, ShortsLibraryRepository::can_pin( 2, false ), '2 pins' );
				same( false, ShortsLibraryRepository::can_pin( 3, false ), '3 pins blocks 4th' );
				same( true, ShortsLibraryRepository::can_pin( 3, true ), 're-pinning existing pin is idempotent' );
			}
		);

		it(
			'validates report statuses and resolve actions',
			static function (): void {
				same( 'open', ShortsLibraryRepository::normalise_report_status( 'open' ), 'open' );
				same( 'dismissed', ShortsLibraryRepository::normalise_report_status( 'dismissed' ), 'dismissed' );
				same( 'removed', ShortsLibraryRepository::normalise_report_status( 'removed' ), 'removed' );
				same( 'all', ShortsLibraryRepository::normalise_report_status( 'all' ), 'all' );
				same( 'open', ShortsLibraryRepository::normalise_report_status( 'bogus' ), 'fallback to open' );

				same( 'dismiss', ShortsLibraryRepository::normalise_resolve_action( 'dismiss' ), 'dismiss' );
				same( 'remove', ShortsLibraryRepository::normalise_resolve_action( 'REMOVE' ), 'remove' );
				same( null, ShortsLibraryRepository::normalise_resolve_action( 'ban' ), 'invalid action' );
			}
		);

		it(
			'requires mutual opt-in and distinct accounts for profile views',
			static function (): void {
				same( false, ShortsLibraryRepository::profile_views_allowed( false, false, 1, 2 ), 'both off' );
				same( false, ShortsLibraryRepository::profile_views_allowed( true, false, 1, 2 ), 'owner off' );
				same( false, ShortsLibraryRepository::profile_views_allowed( false, true, 1, 2 ), 'viewer off' );
				same( false, ShortsLibraryRepository::profile_views_allowed( true, true, 2, 2 ), 'self view' );
				same( false, ShortsLibraryRepository::profile_views_allowed( true, true, 0, 2 ), 'signed out' );
				same( true, ShortsLibraryRepository::profile_views_allowed( true, true, 1, 2 ), 'mutual distinct' );
			}
		);

		it(
			'hides liked tab from strangers unless explicitly public',
			static function (): void {
				same( true, ShortsLibraryRepository::liked_tab_visible( 7, 7, false ), 'owner always sees own' );
				same( false, ShortsLibraryRepository::liked_tab_visible( 7, 8, false ), 'stranger blocked by default' );
				same( false, ShortsLibraryRepository::liked_tab_visible( 7, 0, false ), 'guest blocked by default' );
				same( true, ShortsLibraryRepository::liked_tab_visible( 7, 8, true ), 'stranger sees when public' );
				same( true, ShortsLibraryRepository::liked_tab_visible( 7, 0, true ), 'guest sees when public' );
			}
		);

		it(
			'builds compact UTF-8 excerpts for moderation previews',
			static function (): void {
				same( '', ShortsLibraryRepository::excerpt( "   \n\t  ", 20 ), 'blank becomes empty' );
				same( 'kısa metin', ShortsLibraryRepository::excerpt( "  kısa\n\t metin  ", 20 ), 'whitespace collapsed' );
				same( 'şğüöç…', ShortsLibraryRepository::excerpt( 'şğüöçıİ', 6 ), 'multibyte truncated with ellipsis' );
				same( 'şğüöç', ShortsLibraryRepository::excerpt( 'şğüöç', 5 ), 'exact length not truncated' );
			}
		);
	}
);
