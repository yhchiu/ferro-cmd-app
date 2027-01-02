#!/bin/sh
# Runs every server in one container. Prints `ready` when all of them answer.
set -eu
python3 /servers/fixtures.py
du -sm /srv | cut -f1 | sed 's/$/ MiB of fixtures/'
printf 'not-a-secret\nnot-a-secret\n' | smbpasswd -s -a tester >/dev/null

smbd --foreground --no-process-group --configfile=/servers/smb.conf &
# The same shares on servers that know nothing newer than SMB 2.1, and that encrypt everything.
smb() {
    mkdir -p "/servers/$1"
    sed "s/^smb ports = .*/smb ports = $1\n$2/" /servers/smb.conf >"/servers/$1/smb.conf"
    for folder in 'lock directory' 'state directory' 'cache directory' 'pid directory' 'ncalrpc dir'; do
        sed -i "s|^\[Files\]|$folder = /servers/$1\n&|" "/servers/$1/smb.conf"
    done
    smbd --foreground --no-process-group --configfile="/servers/$1/smb.conf" &
}
smb 1447 'server max protocol = SMB2_10'
smb 1448 'server smb encrypt = required'

mkdir -p /run/sshd
/usr/sbin/sshd -o Port=2222 -o MaxStartups=100 -o MaxSessions=100
setpriv --reuid 1000 --regid 1000 --clear-groups python3 /servers/ftp.py 2121 23000 full &
# Once more for the tests that count what passes: see tools/device-tests.sh.
setpriv --reuid 1000 --regid 1000 --clear-groups python3 /servers/ftp.py 2122 24000 full &
setpriv --reuid 1000 --regid 1000 --clear-groups python3 /servers/ftp.py 2120 23100 basic &
setpriv --reuid 1000 --regid 1000 --clear-groups python3 /servers/ftp.py 2123 25000 crowded &
setpriv --reuid 1000 --regid 1000 --clear-groups python3 /servers/ftp.py 2124 26000 narrow &
python3 /servers/password.py &
# Two more SSH servers that accept only keys, and a service that hands out these keys.
(cd / && FIXTURE_ADDRESS=0.0.0.0 exec python3 /servers/ssh_key_fixture.py sleep infinity) &
mkdir -p /var/run/ganesha /var/lib/nfs/ganesha
rpcbind
ganesha.nfsd -F -L STDOUT -f /servers/nfs.conf &

for port in 1446 1447 1448 2222 2120 2121 2122 2123 2124 2622 2623 2624 2625 111 2049 20048; do
    for _ in $(seq 100); do
        python3 -c "import socket; socket.create_connection(('127.0.0.1', $port), 1)" 2>/dev/null && break
        sleep 0.2
    done
done
echo ready
wait
