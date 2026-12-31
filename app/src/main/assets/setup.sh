#!/bin/bash
set -eo pipefail
export DEBIAN_FRONTEND=noninteractive
export DPKG_DEB_THREADS_MAX=1
unbreak() { dpkg --remove --force-remove-reinstreq hangover-wine 2>/dev/null || true; dpkg --configure -a || true; }
# Önerilen paketler (dbus, avahi, cups, gtk) proot içinde yapılandırılamıyor
echo 'APT::Install-Recommends "false";' > /etc/apt/apt.conf.d/99asw
printf '#!/bin/sh\nexit 101\n' > /usr/sbin/policy-rc.d; chmod +x /usr/sbin/policy-rc.d
unbreak
apt-get update
apt-get install -y curl ca-certificates xkb-data fonts-dejavu-core libvulkan1 mesa-vulkan-drivers libgl1-mesa-dri \
  libgl1 libglx-mesa0 libegl1 libx11-6 libxext6 libxrandr2 libxi6 libxcursor1 libxcomposite1 \
  libxinerama1 libxrender1 libxfixes3 libxxf86vm1 libfreetype6 libfontconfig1 libgnutls30t64 \
  tigervnc-standalone-server x11-xkb-utils
mkdir -p /tmp/w && cd /tmp/w
curl -fL https://github.com/AndreRH/hangover/releases/download/hangover-11.0/hangover_11.0_debian13_trixie_arm64.tar | tar x
if ! apt-get install -y ./*.deb; then
  # dpkg-deb çökerse paketleri sıkıştırmasız yeniden paketle
  unbreak
  apt-get install -y binutils xz-utils zstd
  for f in *.deb; do
    mkdir x; cd x; ar x "../$f"
    for a in control.tar.* data.tar.*; do
      case $a in *.xz) xz -d -T1 "$a";; *.zst) zstd -d --rm "$a";; *.gz) gzip -d "$a";; esac
    done
    ar rc ../new debian-binary control.tar data.tar
    cd ..; rm -r x; mv new "$f"
  done
  apt-get install -y ./*.deb
fi

if [ -e /dev/kgsl-3d0 ]; then
  # Adreno: KGSL destekli Turnip + Zink
  curl -fL https://github.com/lfdevs/mesa-for-android-container/releases/download/mesa-27.0.0-devel-20261129-r2/mesa-for-android-container_27.0.0-devel-20261129-r2_debian_trixie_arm64.tar.gz | tar xz -C / --keep-directory-symlink
else
  # Mali ve diğerleri: Android tarafında çalışan VirGL sunucusu (Termux paketleri)
  T=https://packages.termux.dev/apt
  for r in "termux-main stable" "termux-x11 x11"; do
    set -- $r
    curl -fL "$T/$1/dists/$2/main/binary-aarch64/Packages" | sed "s#^Filename: #Filename: $T/$1/#"
    echo
  done > index
  declare -A seen
  get() {
    [ -n "${seen[$1]}" ] && return 0
    seen[$1]=1
    local s url sum d
    s=$(awk -v p="Package: $1" 'BEGIN{RS="";FS="\n"} $1==p{print;exit}' index)
    [ -z "$s" ] && return 0
    url=$(sed -n 's/^Filename: //p' <<<"$s")
    sum=$(sed -n 's/^SHA256: //p' <<<"$s")
    curl -fLo p.pkg "$url"
    echo "$sum  p.pkg" | sha256sum -c -
    dpkg-deb -x p.pkg /opt/virgl
    for d in $(sed -n 's/^Depends: //p' <<<"$s" | sed 's/([^)]*)//g; s/|[^,]*//g; s/,/ /g'); do get "$d"; done
  }
  get virglrenderer-android
  test -d /opt/virgl
fi

cd /root && rm -rf /tmp/w
wineboot -i
touch /root/.asw-ready
