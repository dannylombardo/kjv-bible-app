project('kjv-bible', version: '2.0.0', meson_version: '>= 1.0', license: 'custom')

app_id = 'io.github.dannylombardo.KJVBible'
version = get_option('app_version') != '' ? get_option('app_version') : meson.project_version()
prefix = get_option('prefix')
bindir = prefix / get_option('bindir')
datadir = prefix / get_option('datadir')
pkgdatadir = datadir / 'kjv-bible'
repo = meson.current_source_dir() / '..'  # the database and typefaces are shared with the phone app

conf = configuration_data({
  'APP_ID': app_id,
  'VERSION': version,
  'DATE': run_command('date', '+%F', check: true).stdout().strip(),
  'BINDIR': bindir,
  'PKGDATADIR': pkgdatadir,
})

# The app
configure_file(input: 'packaging/kjv-bible.in', output: 'kjv-bible', configuration: conf, install_dir: bindir, install_mode: 'rwxr-xr-x')
configure_file(input: 'packaging/VERSION.in', output: 'VERSION', configuration: conf, install_dir: pkgdatadir)
install_subdir('kjv_bible', install_dir: pkgdatadir, exclude_directories: ['__pycache__'])
install_data('data/basemap.db', 'data/daily.json', 'data/defense.json', 'data/style.css', install_dir: pkgdatadir)
install_subdir(repo / 'app/src/main/res/font', install_dir: pkgdatadir / 'fonts', strip_directory: true)
custom_target('bible.db', output: 'bible.db', capture: true, install: true, install_dir: pkgdatadir,
              command: ['gzip', '-dc', '-S', '.dat', repo / 'app/src/main/assets/bible.dat'])

# The recordings, made by tools/pack_audio.py. They are too big for the repository; without them the app has no voices.
if get_option('audio') != ''
  install_subdir(get_option('audio') / 'audio', install_dir: pkgdatadir)
endif

# The desktop
install_subdir('data/icons', install_dir: datadir / 'icons', strip_directory: true)
install_data('data' / app_id + '.gschema.xml', install_dir: datadir / 'glib-2.0/schemas')
desktop = configure_file(input: 'packaging/desktop/app.desktop.in', output: app_id + '.desktop', configuration: conf, install_dir: datadir / 'applications')
metainfo = configure_file(input: 'packaging/desktop/app.metainfo.xml.in', output: app_id + '.metainfo.xml', configuration: conf, install_dir: datadir / 'metainfo')
configure_file(input: 'packaging/desktop/app.service.in', output: app_id + '.service', configuration: conf, install_dir: datadir / 'dbus-1/services')
configure_file(input: 'packaging/desktop/search-provider.ini.in', output: app_id + '.search-provider.ini', configuration: conf,
               install_dir: datadir / 'gnome-shell/search-providers')
configure_file(input: 'packaging/desktop/krunner.desktop.in', output: app_id + '.krunner.desktop', configuration: conf,
               install_dir: datadir / 'krunner/dbusplugins')
install_man('packaging/kjv-bible.1')
if get_option('systemd')
  configure_file(input: 'packaging/desktop/verse.service.in', output: 'kjv-bible-verse.service', configuration: conf, install_dir: prefix / 'lib/systemd/user')
  install_data('packaging/desktop/kjv-bible-verse.timer', install_dir: prefix / 'lib/systemd/user')
endif

validate = find_program('desktop-file-validate', required: false)
if validate.found()
  test('desktop file', validate, args: [desktop])
endif
appstream = find_program('appstreamcli', required: false)
if appstream.found()
  test('metainfo', appstream, args: ['validate', '--no-net', '--explain', metainfo])
endif
schemas = find_program('glib-compile-schemas', required: false)
if schemas.found()
  test('settings schema', schemas, args: ['--strict', '--dry-run', meson.current_source_dir() / 'data'])
endif

gnome = import('gnome')
gnome.post_install(glib_compile_schemas: true, gtk_update_icon_cache: true, update_desktop_database: true)
