#!/bin/sh
# Runs a command while the servers of tools/test-servers answer on 127.0.0.1, for example
#
#     tools/with-test-servers.sh ./gradlew serverTest
#
# It needs Docker. The ports are 1446 to 1448 (Samba), 2222 (SSH), 2622 to 2624 (SSH with keys),
# 2120 to 2124 (FTP), 1111, 2049 and 20048 (NFS) and 2625 (test password).
set -eu
folder=$(cd "$(dirname "$0")" && pwd)
image=ferro-commander-test-servers
docker build --quiet --tag "$image" --file "$folder/test-servers/Dockerfile" "$folder" >/dev/null
ports=
for port in 1446 1447 1448 2222 2120 2121 2122 2123 2124 2622 2623 2624 2625 2049 20048 1111:111 \
        23000-23029 23100-23129 24000-24029 25000-25029 26000-26029; do
    case $port in
        *:*) ports="$ports --publish 127.0.0.1:$port" ;;
        *) ports="$ports --publish 127.0.0.1:$port:$port" ;;
    esac
done
# The files live in memory. NFS needs a file system that can find files again by their handles.
# shellcheck disable=SC2086
container=$(docker run --detach --rm --tmpfs /srv:size=2g --cap-add DAC_READ_SEARCH $ports "$image")
trap 'docker stop --time 1 "$container" >/dev/null' EXIT
trap 'exit 130' INT TERM
for _ in $(seq 120); do
    if docker logs "$container" 2>&1 | grep -q '^ready$'; then
        FERRO_TEST_SERVERS=127.0.0.1 "$@"
        exit
    fi
    sleep 0.5
done
docker logs "$container" >&2
echo 'The test servers did not start' >&2
exit 1
