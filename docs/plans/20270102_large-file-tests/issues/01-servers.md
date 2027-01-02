# 01　測試伺服器

新增 `tools/test-servers/`，用一個容器提供測試需要的所有服務，並產生測資。

| 服務 | 內容 |
|---|---|
| Samba | 一般共享、訪客共享 `Public`、要求加密的共享。另開一個只支援 SMB 2.1 的埠 |
| OpenSSH | 密碼登入的 SFTP |
| FTP | 支援 `REST`、`MLST`、`MLSD` 的伺服器，以及三者都不支援的伺服器 |
| NFSv3 | 使用者空間的 NFS-Ganesha，含 rpcbind |
| 密碼服務 | 埠 2625，沿用裝置測試現有的格式 |

測資為稀疏檔：6 GiB 的檔案在 0、4 GiB 前後與檔尾放置可辨識的內容，沿用 `create_big_zip.py` 產生 20 GiB 的 `Big.zip`，並增加一個起點超過 4 GiB 的項目。另備 5 GiB 的合成影片，索引在檔尾，由腳本產生，不放進 Git。

`tools/run-server-tests.sh` 建立容器、等服務就緒、執行測試、結束後停止容器。

## 驗收

乾淨的 Linux 電腦只需要 Docker 與 JDK 即可執行。測資實際佔用低於 50 MiB。重複執行不留下容器。只監聽 `127.0.0.1`。
