<?php
/**
 * Plugin Name: LedgerPress App
 * Description: Full control panel for the Jonobarta Android app: remote config, content, appearance, notifications, announcements, force update, house ads, links, device registry and stats.
 * Version: 2.3.0
 * Author: LedgerPress
 */
if (!defined('ABSPATH')) exit;

function lp_app_defaults() {
    return [
        // General
        'breaking' => '', 'breaking_url' => '', 'ticker_label' => 'LIVE',
        'maintenance' => 0, 'maintenance_message' => 'We are improving Jonobarta. Please check back shortly.',
        'tagline' => 'Independent. Fearless. Free.',
        // Announcement popup
        'announcement_enabled' => 0, 'announcement_id' => 1,
        'announcement_title' => '', 'announcement_body' => '', 'announcement_url' => '',
        // Force update
        'min_version_code' => 0, 'update_url' => '', 'update_message' => 'A new version of Jonobarta is available. Please update to continue.',
        // Content
        'posts_per_page' => 20, 'hidden_categories' => [], 'category_order' => '',
        'lead_post_id' => 0, 'show_excerpt' => 1,
        // Appearance
        'accent_color' => '#C62828', 'default_theme' => 'light',
        // Notifications
        'notifications_enabled' => 1, 'notification_interval' => 15,
        'notification_categories' => [], 'auto_push_on_publish' => 0,
        // House ad / promo
        'ad_enabled' => 0, 'ad_title' => '', 'ad_body' => '', 'ad_url' => '', 'ad_every' => 6,
        // Links
        'website_url' => home_url('/'), 'facebook_url' => '', 'youtube_url' => '',
        'contact_email' => '', 'privacy_url' => home_url('/privacy-policy/'),
        'terms_url' => home_url('/terms-of-service/'),
    ];
}
function lp_app_settings() {
    $saved = get_option('lp_app_settings', []);
    if (!is_array($saved)) $saved = [];
    // Migrate v1 options.
    if (!isset($saved['breaking']) && get_option('lp_app_breaking')) $saved['breaking'] = get_option('lp_app_breaking');
    if (!isset($saved['maintenance']) && get_option('lp_app_maintenance')) $saved['maintenance'] = get_option('lp_app_maintenance');
    return array_merge(lp_app_defaults(), $saved);
}
function lp_app_tables() {
    global $wpdb;
    $c = $wpdb->get_charset_collate();
    require_once ABSPATH . 'wp-admin/includes/upgrade.php';
    dbDelta("CREATE TABLE {$wpdb->prefix}ledgerpress_push_tokens (
        id BIGINT AUTO_INCREMENT PRIMARY KEY, token VARCHAR(255) UNIQUE,
        platform VARCHAR(20), created_at DATETIME DEFAULT CURRENT_TIMESTAMP) $c;");
    dbDelta("CREATE TABLE {$wpdb->prefix}ledgerpress_app_devices (
        id BIGINT AUTO_INCREMENT PRIMARY KEY, install_id VARCHAR(64) UNIQUE,
        platform VARCHAR(20), app_version VARCHAR(20), opens INT DEFAULT 0,
        first_seen DATETIME DEFAULT CURRENT_TIMESTAMP, last_seen DATETIME DEFAULT CURRENT_TIMESTAMP) $c;");
    dbDelta("CREATE TABLE {$wpdb->prefix}ledgerpress_push_campaigns (
        id BIGINT AUTO_INCREMENT PRIMARY KEY, title VARCHAR(190), body TEXT,
        url VARCHAR(500), post_id BIGINT DEFAULT 0,
        created_at DATETIME DEFAULT CURRENT_TIMESTAMP) $c;");
    dbDelta("CREATE TABLE {$wpdb->prefix}ledgerpress_app_stats (
        day DATE PRIMARY KEY, opens INT DEFAULT 0) $c;");
}
register_activation_hook(__FILE__, 'lp_app_tables');
add_action('admin_init', function () {
    if (get_option('lp_app_db_version') !== '2.0.0') { lp_app_tables(); update_option('lp_app_db_version', '2.0.0'); }
});

add_action('transition_post_status', function ($new, $old, $post) {
    if ($post->post_type !== 'post') return;
    global $wpdb;
    $wpdb->query("DELETE FROM {$wpdb->options} WHERE option_name LIKE '_transient_lp_app_feed_%' OR option_name LIKE '_transient_timeout_lp_app_feed_%'");
}, 9, 3);
/* Auto push campaign when a story is published (optional). */
add_action('transition_post_status', function ($new, $old, $post) {
    if ($new !== 'publish' || $old === 'publish' || $post->post_type !== 'post') return;
    $s = lp_app_settings();
    if (empty($s['auto_push_on_publish'])) return;
    global $wpdb;
    $wpdb->insert($wpdb->prefix . 'ledgerpress_push_campaigns', [
        'title' => 'Jonobarta • Breaking News',
        'body' => wp_strip_all_tags(get_the_title($post)),
        'url' => get_permalink($post), 'post_id' => $post->ID,
    ]);
}, 10, 3);


/* ---------------- App features (v2.3) ----------------
 * One fast payload for the app's native Promise Clock, Rumor Check,
 * Dhaka Live (traffic + load shedding) and Price Truth screens.
 * Reads the theme's accountability/live tables directly (guarded, so
 * a missing table yields an empty section, never an error) and mirrors
 * the theme queries: promises overdue-first, rumors published newest
 * check first, latest price per item, approved live reports from the
 * last 3 hours aggregated per area+type. Works even if the theme is
 * switched, since the tables stay behind by design. */
function lp_app_table_exists($name) {
    global $wpdb;
    $table = $wpdb->prefix . 'ledgerpress_' . $name;
    return $wpdb->get_var($wpdb->prepare('SHOW TABLES LIKE %s', $wpdb->esc_like($table))) === $table;
}
function lp_app_features_data() {
    global $wpdb;
    $out = [
        'promises' => [], 'promise_counts' => ['pending' => 0, 'kept' => 0, 'broken' => 0, 'delayed' => 0, 'overdue' => 0, 'total' => 0],
        'rumors' => [], 'prices' => [],
        'live' => ['areas' => [], 'status' => []],
        'generated_at' => current_time('mysql'),
    ];
    if (lp_app_table_exists('promises')) {
        $t = $wpdb->prefix . 'ledgerpress_promises';
        $today = current_time('Y-m-d');
        $rows = $wpdb->get_results($wpdb->prepare(
            "SELECT id,title,promiser_name,promiser_role,promise_text,promised_on,deadline_on,status,verdict_note,source_url,updated_at
             FROM $t ORDER BY
               CASE WHEN status='pending' AND deadline_on < %s THEN 0
                    WHEN status='pending' THEN 1 ELSE 2 END,
               deadline_on ASC, updated_at DESC LIMIT 50", $today), ARRAY_A);
        foreach ((array)$rows as $r) {
            $r['id'] = (int)$r['id'];
            $r['overdue'] = ($r['status'] === 'pending' && $r['deadline_on'] && $r['deadline_on'] < $today);
            $out['promises'][] = $r;
        }
        foreach ((array)$wpdb->get_results("SELECT status, COUNT(*) c FROM $t GROUP BY status", ARRAY_A) as $r) {
            if (isset($out['promise_counts'][$r['status']])) $out['promise_counts'][$r['status']] = (int)$r['c'];
            $out['promise_counts']['total'] += (int)$r['c'];
        }
        $out['promise_counts']['overdue'] = (int)$wpdb->get_var($wpdb->prepare(
            "SELECT COUNT(*) FROM $t WHERE status='pending' AND deadline_on < %s", $today));
    }
    if (lp_app_table_exists('rumors')) {
        $t = $wpdb->prefix . 'ledgerpress_rumors';
        $rows = $wpdb->get_results(
            "SELECT id,claim,claim_text,verdict,evidence,source_name,source_url,checked_on
             FROM $t WHERE status='published' ORDER BY checked_on DESC, id DESC LIMIT 50", ARRAY_A);
        foreach ((array)$rows as $r) { $r['id'] = (int)$r['id']; $out['rumors'][] = $r; }
    }
    if (lp_app_table_exists('price_items') && lp_app_table_exists('price_entries')) {
        $items = $wpdb->prefix . 'ledgerpress_price_items';
        $entries = $wpdb->prefix . 'ledgerpress_price_entries';
        $rows = $wpdb->get_results(
            "SELECT i.id,i.name,i.unit,i.currency,e.recorded_on,e.official_price,e.market_low,e.market_high,e.source_name,e.source_url
             FROM $items i JOIN $entries e ON e.item_id=i.id
             WHERE i.is_active=1 AND e.recorded_on=(SELECT MAX(recorded_on) FROM $entries WHERE item_id=i.id)
             ORDER BY i.sort_order ASC LIMIT 50", ARRAY_A);
        foreach ((array)$rows as $r) {
            $r['id'] = (int)$r['id'];
            foreach (['official_price','market_low','market_high'] as $k)
                $r[$k] = ($r[$k] === null || $r[$k] === '') ? null : (float)$r[$k];
            // Same gap the site card shows: market high vs official rate.
            $r['gap_percent'] = ($r['official_price'] && $r['market_high'])
                ? (int)round(($r['market_high'] - $r['official_price']) * 100 / $r['official_price']) : 0;
            $out['prices'][] = $r;
        }
    }
    if (lp_app_table_exists('live_areas')) {
        $t = $wpdb->prefix . 'ledgerpress_live_areas';
        $rows = $wpdb->get_results(
            "SELECT id,name,city,latitude,longitude FROM $t
             WHERE city='Dhaka' AND is_active=1 ORDER BY sort_order ASC", ARRAY_A);
        foreach ((array)$rows as $r) {
            $r['id'] = (int)$r['id'];
            $r['latitude'] = $r['latitude'] === null ? null : (float)$r['latitude'];
            $r['longitude'] = $r['longitude'] === null ? null : (float)$r['longitude'];
            $out['live']['areas'][] = $r;
        }
    }
    if (lp_app_table_exists('live_reports')) {
        $t = $wpdb->prefix . 'ledgerpress_live_reports';
        $rows = $wpdb->get_results($wpdb->prepare(
            "SELECT area_id, report_type, status_value, COUNT(*) AS c, MAX(reported_at) AS last_at
             FROM $t WHERE moderation='approved' AND reported_at >= DATE_SUB(%s, INTERVAL 3 HOUR)
             GROUP BY area_id, report_type, status_value", current_time('mysql')), ARRAY_A);
        $best = [];
        foreach ((array)$rows as $r) {
            $key = $r['area_id'] . ':' . $r['report_type'];
            if (!isset($best[$key]) || (int)$r['c'] > $best[$key]['count']) {
                $best[$key] = ['area_id' => (int)$r['area_id'], 'type' => $r['report_type'],
                    'value' => $r['status_value'], 'count' => (int)$r['c'], 'last_at' => $r['last_at']];
            }
        }
        $out['live']['status'] = array_values($best);
    }
    return $out;
}

/* ---------------- REST API ---------------- */
add_action('rest_api_init', function () {
    register_rest_route('ledgerpress/v1', '/app-settings', [
        'methods' => 'GET', 'permission_callback' => '__return_true',
        'callback' => function () {
            global $wpdb;
            $s = lp_app_settings();
            $campaign = $wpdb->get_row("SELECT id,title,body,url,post_id,created_at FROM {$wpdb->prefix}ledgerpress_push_campaigns ORDER BY id DESC LIMIT 1", ARRAY_A);
            $s['app_name'] = get_bloginfo('name');
            $s['maintenance'] = (bool) $s['maintenance'];
            $s['announcement_enabled'] = (bool) $s['announcement_enabled'];
            $s['notifications_enabled'] = (bool) $s['notifications_enabled'];
            $s['ad_enabled'] = (bool) $s['ad_enabled'];
            $s['show_excerpt'] = (bool) $s['show_excerpt'];
            $s['hidden_categories'] = array_map('intval', (array) $s['hidden_categories']);
            $s['notification_categories'] = array_map('intval', (array) $s['notification_categories']);
            $s['category_order'] = array_values(array_filter(array_map('intval', explode(',', (string) $s['category_order']))));
            $s['latest_campaign'] = $campaign ?: null;
            $s['config_version'] = (int) get_option('lp_app_config_version', 1);
            return $s;
        },
    ]);

    // Fast app feed (v2.1): ONE request, only fields the app renders,
    // thumb/card image URLs only, 20s transient so a burst of app opens
    // never hits the DB twice. Replaces posts+media+cats (3 requests,
    // media_details for every size) with a single small payload.
    register_rest_route('ledgerpress/v1', '/app-feed', [
        'methods' => 'GET', 'permission_callback' => '__return_true',
        'callback' => function ($r) {
            $per = max(1, min(30, (int)($r['per_page'] ?? 12)));
            $page = max(1, (int)($r['page'] ?? 1));
            $cat = (int)($r['categories'] ?? 0);
            $search = sanitize_text_field($r['search'] ?? '');
            $key = 'lp_app_feed_' . md5("$per|$page|$cat|$search");
            $hit = get_transient($key);
            if ($hit !== false) return $hit;
            $q = new WP_Query([
                'post_type' => 'post', 'post_status' => 'publish',
                'posts_per_page' => $per, 'paged' => $page,
                'cat' => $cat ?: '', 's' => $search,
                'no_found_rows' => true, 'ignore_sticky_posts' => true,
                'update_post_term_cache' => true,
            ]);
            $out = [];
            foreach ($q->posts as $post) {
                $mid = get_post_thumbnail_id($post);
                $sizes = [];
                if ($mid) {
                    foreach (['medium','medium_large','ledgerpress-thumb','ledgerpress-card'] as $sz) {
                        $u = wp_get_attachment_image_url($mid, $sz);
                        if ($u) $sizes[$sz] = ['source_url' => $u];
                    }
                    $full = wp_get_attachment_image_url($mid, 'full');
                } else $full = '';
                $terms = [];
                foreach (get_the_category($post) as $c) $terms[] = ['name' => $c->name];
                $out[] = [
                    'id' => $post->ID,
                    'date' => get_post_time('Y-m-d\TH:i:s', false, $post),
                    'link' => get_permalink($post),
                    'title' => ['rendered' => get_the_title($post)],
                    'excerpt' => ['rendered' => wp_trim_words(wp_strip_all_tags(get_the_excerpt($post)), 28, '…')],
                    'featured_media' => (int)$mid,
                    'categories' => wp_get_post_categories($post),
                    '_embedded' => [
                        'wp:featuredmedia' => $mid ? [[
                            'source_url' => $full ?: '',
                            'caption' => ['rendered' => wp_get_attachment_caption($mid) ?: ''],
                            'media_details' => ['sizes' => $sizes],
                        ]] : [],
                        'wp:term' => $terms ? [$terms] : [],
                    ],
                ];
            }
            set_transient($key, $out, 20);
            return $out;
        },
    ]);

    // Full article for app post-page parity (v2.2): content + AI summary,
    // Key Points, Open Questions, byline — meta the WP REST API does not
    // expose. No tags / related stories (owner decision 2026-12-22).
    register_rest_route('ledgerpress/v1', '/app-article', [
        'methods' => 'GET', 'permission_callback' => '__return_true',
        'callback' => function ($r) {
            $id = (int)($r['id'] ?? 0);
            $post = $id ? get_post($id) : null;
            if (!$post || $post->post_type !== 'post' || $post->post_status !== 'publish')
                return new WP_Error('not_found', 'Story not found', ['status' => 404]);
            $content = apply_filters('the_content', $post->post_content);
            // AI summary exactly as theme ledgerpress_ai_summary():
            // saved meta, else first two sentences of the story.
            $summary = trim((string)get_post_meta($id, '_ledgerpress_ai_summary', true));
            if (!$summary) {
                $text = preg_replace('/\s+/', ' ', trim(wp_strip_all_tags(strip_shortcodes($post->post_content))));
                if ($text) $summary = implode(' ', array_slice(preg_split('/(?<=[.!?])\s+/', $text), 0, 2));
            }
            // Key Points exactly as theme single.php: extract the in-body
            // "Key Points" heading+list and strip that copy so it never
            // duplicates; then meta lines win, else the body list (max 5),
            // else the first 3 summary sentences. The app shows the box
            // only when at least 2 points come back, same as the site.
            // (v2.2 lacked the summary-sentence fallback, so stories with
            // no meta/body list showed Key Points on the site but not app.)
            $kp_body = [];
            $kp_re = '#<(?:h[2-4]|p)[^>]*>\s*(?:<[^>]+>\s*)*Key\s*[Pp]oints\s*:?\s*(?:</[^>]+>\s*)*</(?:h[2-4]|p)>\s*<(?:ul|ol)[^>]*>(.*?)</(?:ul|ol)>#is';
            if (preg_match($kp_re, $content, $m)) {
                if (preg_match_all('#<li[^>]*>(.*?)</li>#is', $m[1], $li))
                    $kp_body = array_values(array_filter(array_map(
                        function ($v) { return trim(wp_strip_all_tags($v)); }, $li[1])));
                $content = preg_replace($kp_re, '', $content, 1);
            }
            $content = preg_replace('#<(?:aside|div)[^>]*class="[^"]*key-points[^"]*"[^>]*>.*?</(?:aside|div)>#is', '', $content);
            $kp_raw = get_post_meta($id, '_ledgerpress_key_points', true);
            if ($kp_raw) {
                $kp = array_values(array_filter(array_map('trim',
                    preg_split('/\r\n|\r|\n/', (string)$kp_raw))));
            } elseif ($kp_body) {
                $kp = array_slice($kp_body, 0, 5);
            } elseif ($summary) {
                $kp = array_slice(array_values(array_filter(array_map('trim',
                    preg_split('/(?<=[.!?])\s+/', $summary)))), 0, 3);
            } else {
                $kp = [];
            }
            $questions = get_post_meta($id, '_ledgerpress_open_questions', true);
            $questions = is_array($questions)
                ? array_values(array_filter(array_map('sanitize_text_field', $questions))) : [];
            $show_byline = (bool)get_post_meta($id, '_ledgerpress_show_byline', true);
            $byline = $show_byline ? trim((string)get_post_meta($id, '_ledgerpress_byline_name', true)) : '';
            if ($show_byline && !$byline)
                $byline = (string)get_the_author_meta('display_name', (int)$post->post_author);
            $role = $show_byline ? trim((string)get_post_meta($id, '_ledgerpress_byline_role', true)) : '';
            $words = str_word_count(wp_strip_all_tags($content));
            $mid = get_post_thumbnail_id($post);
            $sizes = [];
            if ($mid) foreach (['medium','medium_large','ledgerpress-thumb','ledgerpress-card','large'] as $sz) {
                $u = wp_get_attachment_image_url($mid, $sz);
                if ($u) $sizes[$sz] = ['source_url' => $u];
            }
            $terms = [];
            foreach (get_the_category($post) as $c) $terms[] = ['name' => $c->name];
            return [
                'id' => $post->ID,
                'date' => get_post_time('Y-m-d\TH:i:s', false, $post),
                'modified' => get_post_modified_time('Y-m-d\TH:i:s', false, $post),
                'link' => get_permalink($post),
                'title' => ['rendered' => get_the_title($post)],
                'excerpt' => ['rendered' => get_the_excerpt($post)],
                'content' => ['rendered' => $content],
                'featured_media' => (int)$mid,
                'categories' => wp_get_post_categories($post),
                'ai_summary' => $summary,
                'key_points' => $kp,
                'open_questions' => $questions,
                'byline_name' => $byline,
                'byline_role' => $role,
                'reading_time' => max(1, (int)round($words / 200)),
                '_embedded' => [
                    'wp:featuredmedia' => $mid ? [[
                        'source_url' => wp_get_attachment_image_url($mid, 'full') ?: '',
                        'caption' => ['rendered' => wp_get_attachment_caption($mid) ?: ''],
                        'media_details' => ['sizes' => $sizes],
                    ]] : [],
                    'wp:term' => $terms ? [$terms] : [],
                ],
            ];
        },
    ]);
    // Native feature screens (v2.3): Promise Clock, Rumor Check,
    // Dhaka Live (traffic + load shedding), Price Truth — one request.
    register_rest_route('ledgerpress/v1', '/app-features', [
        'methods' => 'GET', 'permission_callback' => '__return_true',
        'callback' => function () { return lp_app_features_data(); },
    ]);
    register_rest_route('ledgerpress/v1', '/push-token', [
        'methods' => 'POST', 'permission_callback' => '__return_true',
        'callback' => function ($r) {
            $t = sanitize_text_field($r['token'] ?? '');
            if (!$t) return new WP_Error('no_token', 'Token required', ['status' => 400]);
            global $wpdb;
            $wpdb->replace($wpdb->prefix . 'ledgerpress_push_tokens', [
                'token' => $t, 'platform' => sanitize_text_field($r['platform'] ?? 'android')]);
            return ['ok' => true];
        },
    ]);
    // Anonymous app-open ping for stats (install id is a random UUID, no personal data).
    register_rest_route('ledgerpress/v1', '/app-ping', [
        'methods' => 'POST', 'permission_callback' => '__return_true',
        'callback' => function ($r) {
            $id = sanitize_text_field($r['install_id'] ?? '');
            if (!$id || strlen($id) > 64) return new WP_Error('no_id', 'install_id required', ['status' => 400]);
            global $wpdb;
            $now = current_time('mysql');
            $wpdb->query($wpdb->prepare(
                "INSERT INTO {$wpdb->prefix}ledgerpress_app_devices (install_id, platform, app_version, opens, first_seen, last_seen)
                 VALUES (%s,%s,%s,1,%s,%s) ON DUPLICATE KEY UPDATE opens=opens+1, app_version=VALUES(app_version), last_seen=VALUES(last_seen)",
                $id, sanitize_text_field($r['platform'] ?? 'android'),
                sanitize_text_field($r['app_version'] ?? ''), $now, $now));
            $wpdb->query($wpdb->prepare(
                "INSERT INTO {$wpdb->prefix}ledgerpress_app_stats (day, opens) VALUES (%s,1)
                 ON DUPLICATE KEY UPDATE opens=opens+1", current_time('Y-m-d')));
            return ['ok' => true];
        },
    ]);
});

/* ---------------- Admin ---------------- */
add_action('admin_menu', function () {
    add_menu_page('App Control', 'App Control', 'manage_options', 'lp-app', 'lp_app_admin_page', 'dashicons-smartphone', 58);
});
function lp_app_field($label, $name, $value, $type = 'text', $help = '') {
    echo '<tr><th scope="row"><label for="lp_' . esc_attr($name) . '">' . esc_html($label) . '</label></th><td>';
    if ($type === 'checkbox') {
        echo '<label><input type="checkbox" id="lp_' . esc_attr($name) . '" name="' . esc_attr($name) . '" value="1" ' . checked(1, $value, false) . '> Enabled</label>';
    } elseif ($type === 'textarea') {
        echo '<textarea id="lp_' . esc_attr($name) . '" name="' . esc_attr($name) . '" rows="3" class="large-text">' . esc_textarea($value) . '</textarea>';
    } elseif ($type === 'color') {
        echo '<input type="color" id="lp_' . esc_attr($name) . '" name="' . esc_attr($name) . '" value="' . esc_attr($value) . '">';
    } elseif ($type === 'number') {
        echo '<input type="number" id="lp_' . esc_attr($name) . '" name="' . esc_attr($name) . '" value="' . esc_attr($value) . '" class="small-text">';
    } else {
        echo '<input type="' . esc_attr($type) . '" id="lp_' . esc_attr($name) . '" name="' . esc_attr($name) . '" value="' . esc_attr($value) . '" class="regular-text">';
    }
    if ($help) echo '<p class="description">' . esc_html($help) . '</p>';
    echo '</td></tr>';
}
function lp_app_admin_page() {
    if (!current_user_can('manage_options')) return;
    global $wpdb;
    // Save settings
    if (isset($_POST['lp_save']) && check_admin_referer('lp_app')) {
        $text = ['breaking','ticker_label','maintenance_message','tagline','announcement_title','announcement_body','update_message','ad_title','ad_body'];
        $url  = ['breaking_url','announcement_url','update_url','ad_url','website_url','facebook_url','youtube_url','privacy_url','terms_url'];
        $bool = ['maintenance','announcement_enabled','show_excerpt','notifications_enabled','auto_push_on_publish','ad_enabled'];
        $num  = ['announcement_id','min_version_code','posts_per_page','lead_post_id','notification_interval','ad_every'];
        $s = lp_app_settings();
        foreach ($text as $k) $s[$k] = sanitize_text_field(wp_unslash($_POST[$k] ?? ''));
        foreach ($url as $k) $s[$k] = esc_url_raw(wp_unslash($_POST[$k] ?? ''));
        foreach ($bool as $k) $s[$k] = isset($_POST[$k]) ? 1 : 0;
        foreach ($num as $k) $s[$k] = max(0, intval($_POST[$k] ?? 0));
        $s['posts_per_page'] = min(50, max(5, $s['posts_per_page'] ?: 20));
        $s['notification_interval'] = min(240, max(5, $s['notification_interval'] ?: 15));
        $s['ad_every'] = min(30, max(2, $s['ad_every'] ?: 6));
        $s['contact_email'] = sanitize_email(wp_unslash($_POST['contact_email'] ?? ''));
        $color = sanitize_hex_color(wp_unslash($_POST['accent_color'] ?? ''));
        if ($color) $s['accent_color'] = $color;
        $s['default_theme'] = in_array($_POST['default_theme'] ?? 'light', ['light','dark'], true) ? $_POST['default_theme'] : 'light';
        $s['hidden_categories'] = array_map('intval', (array) ($_POST['hidden_categories'] ?? []));
        $s['notification_categories'] = array_map('intval', (array) ($_POST['notification_categories'] ?? []));
        $s['category_order'] = implode(',', array_filter(array_map('intval', explode(',', sanitize_text_field(wp_unslash($_POST['category_order'] ?? ''))))));
        update_option('lp_app_settings', $s);
        update_option('lp_app_config_version', (int) get_option('lp_app_config_version', 1) + 1);
        echo '<div class="notice notice-success"><p>App settings saved. The app picks them up on next launch.</p></div>';
    }
    // Send manual push campaign
    if (isset($_POST['lp_push']) && check_admin_referer('lp_app_push')) {
        $title = sanitize_text_field(wp_unslash($_POST['push_title'] ?? ''));
        $body  = sanitize_text_field(wp_unslash($_POST['push_body'] ?? ''));
        if ($title && $body) {
            $wpdb->insert($wpdb->prefix . 'ledgerpress_push_campaigns', [
                'title' => $title, 'body' => $body,
                'url' => esc_url_raw(wp_unslash($_POST['push_url'] ?? '')), 'post_id' => 0]);
            echo '<div class="notice notice-success"><p>Push queued. Installed apps receive it on their next notification check.</p></div>';
        }
    }
    if (isset($_POST['lp_reset']) && check_admin_referer('lp_app')) {
        delete_option('lp_app_settings');
        echo '<div class="notice notice-warning"><p>App settings reset to defaults.</p></div>';
    }
    $s = lp_app_settings();
    $devices = (int) $wpdb->get_var("SELECT COUNT(*) FROM {$wpdb->prefix}ledgerpress_app_devices");
    $active7 = (int) $wpdb->get_var("SELECT COUNT(*) FROM {$wpdb->prefix}ledgerpress_app_devices WHERE last_seen >= DATE_SUB(NOW(), INTERVAL 7 DAY)");
    $opens_today = (int) $wpdb->get_var($wpdb->prepare("SELECT opens FROM {$wpdb->prefix}ledgerpress_app_stats WHERE day=%s", current_time('Y-m-d')));
    $opens_7 = (int) $wpdb->get_var("SELECT COALESCE(SUM(opens),0) FROM {$wpdb->prefix}ledgerpress_app_stats WHERE day >= DATE_SUB(CURDATE(), INTERVAL 6 DAY)");
    $tokens = (int) $wpdb->get_var("SELECT COUNT(*) FROM {$wpdb->prefix}ledgerpress_push_tokens");
    $versions = $wpdb->get_results("SELECT app_version, COUNT(*) n FROM {$wpdb->prefix}ledgerpress_app_devices GROUP BY app_version ORDER BY n DESC LIMIT 6");
    $campaigns = $wpdb->get_results("SELECT * FROM {$wpdb->prefix}ledgerpress_push_campaigns ORDER BY id DESC LIMIT 8");
    $cats = get_categories(['hide_empty' => false]);
    $recent = get_posts(['numberposts' => 30, 'post_status' => 'publish']);
    ?>
    <div class="wrap">
      <h1>Jonobarta App Control</h1>
      <p>Every change here reaches the installed app on its next launch — no app update needed.
         API: <code><?php echo esc_html(rest_url('ledgerpress/v1/app-settings')); ?></code></p>
      <div style="display:flex;gap:12px;flex-wrap:wrap;margin:14px 0">
        <?php foreach ([['Installed devices',$devices],['Active (7 days)',$active7],['Opens today',$opens_today],['Opens (7 days)',$opens_7],['Push tokens',$tokens]] as $card): ?>
        <div style="background:#fff;border:1px solid #dcdcde;border-radius:8px;padding:14px 20px;min-width:140px">
          <div style="font-size:26px;font-weight:700"><?php echo esc_html($card[1]); ?></div>
          <div style="color:#646970"><?php echo esc_html($card[0]); ?></div>
        </div><?php endforeach; ?>
        <div style="background:#fff;border:1px solid #dcdcde;border-radius:8px;padding:14px 20px;min-width:180px">
          <div style="font-weight:700;margin-bottom:4px">App versions</div>
          <?php if ($versions) foreach ($versions as $v) echo '<div>' . esc_html($v->app_version ?: 'unknown') . ' — ' . esc_html($v->n) . ' devices</div>';
                else echo '<div style="color:#646970">No devices yet</div>'; ?>
        </div>
      </div>

      <form method="post">
      <?php wp_nonce_field('lp_app'); ?>
      <h2>General &amp; Breaking</h2>
      <table class="form-table">
        <?php
        lp_app_field('Breaking banner text', 'breaking', $s['breaking'], 'text', 'Shown in the red LIVE ticker instead of headlines. Leave empty for headlines.');
        lp_app_field('Breaking link', 'breaking_url', $s['breaking_url'], 'url', 'Opens when the ticker is tapped.');
        lp_app_field('Ticker label', 'ticker_label', $s['ticker_label']);
        lp_app_field('Tagline', 'tagline', $s['tagline']);
        lp_app_field('Maintenance mode', 'maintenance', $s['maintenance'], 'checkbox', 'Blocks the whole app with the message below.');
        lp_app_field('Maintenance message', 'maintenance_message', $s['maintenance_message'], 'textarea');
        ?>
      </table>
      <h2>Announcement popup</h2>
      <table class="form-table">
        <?php
        lp_app_field('Show announcement', 'announcement_enabled', $s['announcement_enabled'], 'checkbox', 'Shown once per announcement ID. Increase the ID to show a new one.');
        lp_app_field('Announcement ID', 'announcement_id', $s['announcement_id'], 'number');
        lp_app_field('Title', 'announcement_title', $s['announcement_title']);
        lp_app_field('Body', 'announcement_body', $s['announcement_body'], 'textarea');
        lp_app_field('Link', 'announcement_url', $s['announcement_url'], 'url');
        ?>
      </table>
      <h2>Force update</h2>
      <table class="form-table">
        <?php
        lp_app_field('Minimum version code', 'min_version_code', $s['min_version_code'], 'number', 'Apps below this version code must update. 0 = off. Current app: 12 (v11.0).');
        lp_app_field('Update link', 'update_url', $s['update_url'], 'url', 'Play Store or APK download link.');
        lp_app_field('Update message', 'update_message', $s['update_message'], 'textarea');
        ?>
      </table>
      <h2>Content</h2>
      <table class="form-table">
        <?php lp_app_field('Stories per page', 'posts_per_page', $s['posts_per_page'], 'number'); ?>
        <tr><th scope="row">Lead story override</th><td>
          <select name="lead_post_id"><option value="0">— Automatic (latest) —</option>
          <?php foreach ($recent as $p): ?>
            <option value="<?php echo esc_attr($p->ID); ?>" <?php selected($s['lead_post_id'], $p->ID); ?>><?php echo esc_html(wp_trim_words(get_the_title($p), 12)); ?></option>
          <?php endforeach; ?></select>
          <p class="description">Pinned as the big lead story on Home.</p></td></tr>
        <tr><th scope="row">Hide categories</th><td>
          <?php foreach ($cats as $c): ?>
            <label style="display:inline-block;margin:0 14px 6px 0"><input type="checkbox" name="hidden_categories[]" value="<?php echo esc_attr($c->term_id); ?>" <?php checked(in_array($c->term_id, (array)$s['hidden_categories'])); ?>> <?php echo esc_html($c->name); ?> (<?php echo esc_html($c->term_id); ?>)</label>
          <?php endforeach; ?></td></tr>
        <?php
        lp_app_field('Category order (IDs)', 'category_order', $s['category_order'], 'text', 'Comma-separated category IDs shown first, e.g. 5,2,9. Others follow by size.');
        lp_app_field('Show excerpt on lead', 'show_excerpt', $s['show_excerpt'], 'checkbox');
        ?>
      </table>
      <h2>Appearance</h2>
      <table class="form-table">
        <?php lp_app_field('Accent color', 'accent_color', $s['accent_color'], 'color'); ?>
        <tr><th scope="row">Default theme</th><td>
          <select name="default_theme">
            <option value="light" <?php selected($s['default_theme'], 'light'); ?>>Bright / Light</option>
            <option value="dark" <?php selected($s['default_theme'], 'dark'); ?>>Dark</option>
          </select>
          <p class="description">Only for readers who never toggled dark/light themselves.</p></td></tr>
      </table>
      <h2>Notifications</h2>
      <table class="form-table">
        <?php
        lp_app_field('Notifications', 'notifications_enabled', $s['notifications_enabled'], 'checkbox');
        lp_app_field('Check interval (minutes)', 'notification_interval', $s['notification_interval'], 'number');
        lp_app_field('Auto push on publish', 'auto_push_on_publish', $s['auto_push_on_publish'], 'checkbox', 'Every published story also becomes a push campaign.');
        ?>
        <tr><th scope="row">Notify only these categories</th><td>
          <?php foreach ($cats as $c): ?>
            <label style="display:inline-block;margin:0 14px 6px 0"><input type="checkbox" name="notification_categories[]" value="<?php echo esc_attr($c->term_id); ?>" <?php checked(in_array($c->term_id, (array)$s['notification_categories'])); ?>> <?php echo esc_html($c->name); ?></label>
          <?php endforeach; ?>
          <p class="description">None ticked = notify for all categories.</p></td></tr>
      </table>
      <h2>House ad / promo card</h2>
      <table class="form-table">
        <?php
        lp_app_field('Show promo card', 'ad_enabled', $s['ad_enabled'], 'checkbox');
        lp_app_field('Promo title', 'ad_title', $s['ad_title']);
        lp_app_field('Promo body', 'ad_body', $s['ad_body'], 'textarea');
        lp_app_field('Promo link', 'ad_url', $s['ad_url'], 'url');
        lp_app_field('Show after every N stories', 'ad_every', $s['ad_every'], 'number');
        ?>
      </table>
      <h2>Links (app drawer)</h2>
      <table class="form-table">
        <?php
        lp_app_field('Website', 'website_url', $s['website_url'], 'url');
        lp_app_field('Facebook page', 'facebook_url', $s['facebook_url'], 'url');
        lp_app_field('YouTube channel', 'youtube_url', $s['youtube_url'], 'url');
        lp_app_field('Contact email', 'contact_email', $s['contact_email'], 'email');
        lp_app_field('Privacy policy', 'privacy_url', $s['privacy_url'], 'url');
        lp_app_field('Terms of service', 'terms_url', $s['terms_url'], 'url');
        ?>
      </table>
      <p>
        <button class="button button-primary button-large" name="lp_save">Save app settings</button>
        <button class="button" name="lp_reset" onclick="return confirm('Reset all app settings to defaults?')">Reset to defaults</button>
      </p>
      </form>

      <hr>
      <h2>Send push notification</h2>
      <form method="post">
        <?php wp_nonce_field('lp_app_push'); ?>
        <table class="form-table">
          <tr><th scope="row">Title</th><td><input name="push_title" class="regular-text" placeholder="Jonobarta • Breaking News"></td></tr>
          <tr><th scope="row">Message</th><td><textarea name="push_body" rows="2" class="large-text"></textarea></td></tr>
          <tr><th scope="row">Link (optional)</th><td><input name="push_url" type="url" class="regular-text"></td></tr>
        </table>
        <button class="button button-primary" name="lp_push">Queue push to all devices</button>
      </form>
      <?php if ($campaigns): ?>
      <h3>Recent pushes</h3>
      <table class="widefat striped"><thead><tr><th>When</th><th>Title</th><th>Message</th></tr></thead><tbody>
      <?php foreach ($campaigns as $c): ?>
        <tr><td><?php echo esc_html($c->created_at); ?></td><td><?php echo esc_html($c->title); ?></td><td><?php echo esc_html($c->body); ?></td></tr>
      <?php endforeach; ?></tbody></table>
      <?php endif; ?>
    </div>
    <?php
}
