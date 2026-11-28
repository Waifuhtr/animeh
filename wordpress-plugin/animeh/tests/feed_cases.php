<?php
/**
 * Unit tests for AnimehTok Phase C pure feed scoring rules (`FeedScore`).
 *
 * Loaded by `tests/run.php` without WordPress.
 *
 * @package Animeh
 */

declare( strict_types = 1 );

namespace Animeh\Tests;

use Animeh\Support\FeedScore;

describe(
	'FeedScore',
	static function (): void {
		it(
			'ranks completed watch above like and preserves plan §0 event weights',
			static function (): void {
				ok(
					FeedScore::weight( 'complete' ) > FeedScore::weight( 'like' ),
					'tam izleme beğeniden yüksek olmalı'
				);
				ok(
					FeedScore::weight( 'loop' ) > FeedScore::weight( 'complete' ),
					'tekrar izleme tam izlemeden yüksek olmalı'
				);

				same( -2.0, FeedScore::weight( 'skip' ), 'skip' );
				same( -10.0, FeedScore::weight( 'not_interested' ), 'not_interested' );
				same( 2.0, FeedScore::weight( 'like' ), 'like' );
				same( 4.0, FeedScore::weight( 'comment' ), 'comment' );
				same( 5.0, FeedScore::weight( 'save' ), 'save' );
				same( 6.0, FeedScore::weight( 'repost' ), 'repost' );
				same( 8.0, FeedScore::weight( 'complete' ), 'complete' );
				same( 12.0, FeedScore::weight( 'loop' ), 'loop' );
				same( 0.0, FeedScore::weight( 'unknown' ), 'unknown' );
			}
		);

		it(
			'computes watch_flags and event_delta for skip, partial, complete and loop',
			static function (): void {
				// Fast skip (< 2s)
				same( array( 'completed' => false, 'skipped' => true ), FeedScore::watch_flags( 1200, 15000, 0 ), 'skip flags' );
				same( -2.0, FeedScore::event_delta( 1200, 15000, 0 ), 'skip delta' );

				// Partial watch (between 2s and 90%)
				same( array( 'completed' => false, 'skipped' => false ), FeedScore::watch_flags( 5000, 15000, 0 ), 'partial flags' );
				same( 0.0, FeedScore::event_delta( 5000, 15000, 0 ), 'partial delta' );

				// Completed watch (>= 90%)
				same( array( 'completed' => true, 'skipped' => false ), FeedScore::watch_flags( 9000, 10000, 0 ), 'complete flags' );
				same( 8.0, FeedScore::event_delta( 9000, 10000, 0 ), 'complete delta' );

				// Replayed watch (loops > 0)
				same( array( 'completed' => true, 'skipped' => false ), FeedScore::watch_flags( 20000, 10000, 1 ), 'loop flags' );
				same( 12.0, FeedScore::event_delta( 20000, 10000, 1 ), 'loop delta' );

				// Unknown duration (0): never counted as complete unless loops > 0
				same( array( 'completed' => false, 'skipped' => false ), FeedScore::watch_flags( 5000, 0, 0 ), 'unknown duration partial' );
				same( array( 'completed' => true, 'skipped' => false ), FeedScore::watch_flags( 5000, 0, 1 ), 'unknown duration loop' );
			}
		);

		it(
			'scores a video carrying a not-interested tag lower than an otherwise identical peer',
			static function (): void {
				$user_affinity = array(
					'anime'   => 6.0,
					'spoiler' => FeedScore::WEIGHT_NOT_INTERESTED,
				);

				$clean_affinity   = FeedScore::tag_affinity_sum( array( 'anime' ), $user_affinity );
				$disliked_affinity = FeedScore::tag_affinity_sum( array( 'anime', 'spoiler' ), $user_affinity );

				$clean_score    = FeedScore::score( 20.0, $clean_affinity, 12.0 );
				$disliked_score = FeedScore::score( 20.0, $disliked_affinity, 12.0 );

				ok(
					$disliked_score < $clean_score,
					'ilgilenmiyorum etiketi taşıyan video daha düşük puan almalı'
				);
			}
		);

		it(
			'decays recency to exactly 0.5 at 72 hours',
			static function (): void {
				same( 1.0, FeedScore::recency( 0.0 ), '0 saat' );
				same( 1.0, FeedScore::recency( -5.0 ), 'negatif yaş kırpılır' );
				same( 0.5, FeedScore::recency( 72.0 ), '72 saat yarı ömür' );
				same( 0.25, FeedScore::recency( 144.0 ), '144 saat çeyrek' );
				ok( FeedScore::recency( 24.0 ) > 0.5 && FeedScore::recency( 24.0 ) < 1.0, '24 saat arada' );
			}
		);

		it(
			'diversify pushes the third consecutive item from the same creator behind the next creator',
			static function (): void {
				$list = array(
					array( 'id' => 1, 'user_id' => 10 ),
					array( 'id' => 2, 'user_id' => 10 ),
					array( 'id' => 3, 'user_id' => 10 ),
					array( 'id' => 4, 'user_id' => 20 ),
					array( 'id' => 5, 'user_id' => 10 ),
				);

				$out = FeedScore::diversify( $list, 2 );
				$ids = array_map( static fn( array $r ): int => (int) $r['id'], $out );

				same( array( 1, 2, 4, 3, 5 ), $ids, '3. aynı yaratıcı 4. öğenin arkasına itilmeli' );

				// When only one creator remains, nothing is dropped.
				$single = array(
					array( 'id' => 1, 'user_id' => 99 ),
					array( 'id' => 2, 'user_id' => 99 ),
					array( 'id' => 3, 'user_id' => 99 ),
				);
				same( 3, count( FeedScore::diversify( $single, 2 ) ), 'tek yaratıcıda öğe kaybolmaz' );
			}
		);

		it(
			'computes exploration slots as ceil(0.2 * n) and weaves exploration items without duplicates',
			static function (): void {
				same( 0, FeedScore::exploration_slots( 0 ), '0 öğe' );
				same( 1, FeedScore::exploration_slots( 1 ), '1 öğe' );
				same( 1, FeedScore::exploration_slots( 5 ), '5 öğe' );
				same( 2, FeedScore::exploration_slots( 6 ), '6 öğe' );
				same( 2, FeedScore::exploration_slots( 10 ), '10 öğe' );
				same( 4, FeedScore::exploration_slots( 20 ), '20 öğe' );

				$candidates = array();
				for ( $i = 1; $i <= 10; $i++ ) {
					$candidates[] = array(
						'id'           => $i,
						'user_id'      => $i,
						'tag_affinity' => $i <= 8 ? 10.0 : 0.0,
						'created_at'   => sprintf( '2026-11-%02d 12:00:00', $i ),
					);
				}

				$mixed = FeedScore::inject_exploration( $candidates );
				same( 10, count( $mixed ), 'tüm adaylar korunur' );

				$ids = array_map( static fn( array $r ): int => (int) $r['id'], $mixed );
				same( 10, count( array_unique( $ids ) ), 'tekrarlanan video yok' );

				// Exploration items (9, 10) should be promoted into slots 5 and 10 (index 4 and 9).
				same( 10, $ids[4], 'ilk keşif yuvasında en yeni keşif videosu' );
				same( 9, $ids[9], 'ikinci keşif yuvasında diğer keşif videosu' );
			}
		);

		it(
			'validates and normalises Turkish keyword filters up to 40 UTF-8 characters',
			static function (): void {
				same( 'KEYWORD_REQUIRED', FeedScore::validate_keyword( '' ), 'boş' );
				same( 'KEYWORD_REQUIRED', FeedScore::validate_keyword( "  \t\n " ), 'sadece boşluk' );
				same( '', FeedScore::validate_keyword( 'Spoiler' ), 'normal' );
				same( 'izleme', FeedScore::normalise_keyword( '  İZLEME  ' ), 'Türkçe İ katlama' );
				same( 'çok iyi', FeedScore::normalise_keyword( "  Çok   İyi " ), 'boşluk birleştirme' );

				$forty = str_repeat( 'şğüöç', 8 );
				same( 40, mb_strlen( $forty, 'UTF-8' ), '40 karakter fixture' );
				same( '', FeedScore::validate_keyword( $forty ), '40 Türkçe karakter geçerli' );
				same( 'KEYWORD_TOO_LONG', FeedScore::validate_keyword( $forty . 'ı' ), '41 karakter reddedilir' );
			}
		);
	}
);
