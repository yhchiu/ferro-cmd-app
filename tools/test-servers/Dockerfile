# Servers for the integration tests. Not for any other use: the account and its password are public.
# Build with the folder `tools` as context.
FROM debian:12-slim AS film
RUN apt-get update && apt-get install -y --no-install-recommends ffmpeg \
    && ffmpeg -loglevel error -f lavfi -i testsrc2=size=640x360:rate=25 -f lavfi -i sine=440 \
        -t 60 -c:v libx264 -profile:v baseline -pix_fmt yuv420p -b:v 500k -g 50 -c:a aac -b:a 64k \
        /film.mp4

FROM debian:12-slim
RUN apt-get update \
    && apt-get install -y --no-install-recommends samba openssh-server nfs-ganesha nfs-ganesha-vfs \
        rpcbind python3-pyftpdlib python3-cryptography python3-bcrypt openssl \
    && rm -rf /var/lib/apt/lists/* \
    && useradd --create-home --uid 1000 tester \
    && echo tester:not-a-secret | chpasswd
COPY --from=film /film.mp4 /servers/
COPY create_big_zip.py create_zip_fixture.py ssh_key_fixture.py test-servers/ /servers/
CMD ["/servers/start.sh"]
