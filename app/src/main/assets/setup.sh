#!/bin/bash
set -eo pipefail
export DEBIAN_FRONTEND=noninteractive
apt-get update
apt-get install -y curl ca-certificates xkb-data fonts-dejavu-core libvulkan1 mesa-vulkan-drivers libgl1-mesa-dri
mkdir -p /tmp/w && cd /tmp/w
curl -fL https://github.com/AndreRH/hangover/releases/download/hangover-11.0/hangover_11.0_debian13_trixie_arm64.tar | tar x
apt-get install -y ./*.deb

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
