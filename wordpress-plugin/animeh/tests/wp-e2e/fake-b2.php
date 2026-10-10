<?php
// Test-only mu-plugin: requests to the fake bucket host are answered as S3
// would, and PUT bodies are kept on disk so a test can see what was stored.
add_filter( 'pre_http_request', static function ( $pre, $args, $url ) {
	if ( ! str_contains( (string) $url, 'fake-b2.test' ) ) {
		return $pre;
	}
	if ( 'PUT' === ( $args['method'] ?? '' ) ) {
		$path = (string) parse_url( $url, PHP_URL_PATH );
		file_put_contents( dirname( ABSPATH ) . '/fakebucket/' . str_replace( '/', '__', ltrim( $path, '/' ) ), (string) ( $args['body'] ?? '' ) );
	}
	return array( 'headers' => array( 'etag' => '"abc"' ), 'body' => '', 'response' => array( 'code' => 200, 'message' => 'OK' ), 'cookies' => array(), 'filename' => null );
}, 10, 3 );
