#!/usr/bin/env bash
# A throwaway WordPress (SQLite, no MySQL needed) with this plugin active,
# for end-to-end tests of the REST API. Everything lives under $WP_ROOT.
#
#   PHP=/path/to/php bash setup.sh
#   WP_PHP_ARGS="-d max_file_uploads=3" for tighter PHP limits
# && python3 novel.py && python3 novel_images.py
set -euo pipefail
PHP="${PHP:-php}"
WP_ROOT="${WP_ROOT:-/tmp/wp}"
PORT="${WP_PORT:-8099}"
PLUGIN="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
mkdir -p "$WP_ROOT" && cd "$WP_ROOT"
if [ ! -d wordpress ]; then
  curl -sL -o wp.tgz https://wordpress.org/latest.tar.gz && tar -xzf wp.tgz && rm wp.tgz
  curl -sL -o sq.zip https://downloads.wordpress.org/plugin/sqlite-database-integration.latest-stable.zip
  python3 -c "import zipfile;zipfile.ZipFile('sq.zip').extractall('wordpress/wp-content/plugins')" && rm sq.zip
  curl -sL -o wp-cli.phar https://raw.githubusercontent.com/wp-cli/builds/gh-pages/phar/wp-cli.phar
  cp wordpress/wp-content/plugins/sqlite-database-integration/db.copy wordpress/wp-content/db.php
  sed -i "s#{SQLITE_IMPLEMENTATION_FOLDER_PATH}#$WP_ROOT/wordpress/wp-content/plugins/sqlite-database-integration#; s#{SQLITE_PLUGIN}#sqlite-database-integration/load.php#" wordpress/wp-content/db.php
  cp wordpress/wp-config-sample.php wordpress/wp-config.php
  sed -i "s#define( 'DB_NAME', 'database_name_here' );#define( 'DB_NAME', 'wp' ); define( 'DB_DIR', '$WP_ROOT/db/' ); define( 'DB_FILE', 'wp.sqlite' );#" wordpress/wp-config.php
  mkdir -p wordpress/wp-content/mu-plugins
  cp "$PLUGIN/tests/wp-e2e/fake-b2.php" wordpress/wp-content/mu-plugins/
fi
ln -sfn "$PLUGIN" wordpress/wp-content/plugins/animeh
rm -rf db fakebucket && mkdir -p db fakebucket
cd wordpress
"$PHP" ../wp-cli.phar core install --url="http://127.0.0.1:$PORT" --title=Test --admin_user=admin --admin_password=adminpass123 --admin_email=a@example.com --skip-email >/dev/null
"$PHP" ../wp-cli.phar plugin activate animeh >/dev/null
"$PHP" ../wp-cli.phar rewrite structure '/%postname%/' >/dev/null
# Anchored to the php binary, so it never matches the shell that runs this.
pkill -f -- "^$PHP .*-S 127.0.0.1:$PORT" 2>/dev/null || true
setsid "$PHP" ${WP_PHP_ARGS:-} -S "127.0.0.1:$PORT" -t "$WP_ROOT/wordpress" > "$WP_ROOT/server.log" 2>&1 < /dev/null &
sleep 1
echo "WordPress http://127.0.0.1:$PORT (admin / adminpass123)"
