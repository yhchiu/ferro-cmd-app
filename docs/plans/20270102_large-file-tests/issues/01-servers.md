# 01　測試伺服器

新增 `tools/test-servers/`，用一個容器提供測試需要的所有服務，並產生測資。

| 服務 | 內容 |
|---|---|
| Samba | 一般共享 `Files`、訪客共享 `Public`、要求加密的共享 `Encrypted`、沒有權限的共享 `Locked`。另開兩個埠，一個只支援 SMB 2.1，一個要求全部加密 |
| OpenSSH | 密碼登入的 SFTP |
| FTP | 支援 `REST`、`MLST`、`MLSD` 的伺服器，以及三者都不支援的伺服器 |
| NFSv3 | 使用者空間的 NFS-Ganesha，含 rpcbind |
| 密碼服務 | 埠 2625，沿用裝置測試現有的格式 |

所有服務共用同一個資料夾，測資為稀疏檔：

| 檔案 | 大小 | 內容 |
|---|---|---|
| `Places.bin` | 6 GiB | 在檔頭、2 與 4 GiB 兩側、5 GiB 與檔尾寫入該處的位移 |
| `Big.zip` | 20 GiB | `create_big_zip.py` 產生，增加起點超過 4 GiB 的文字與影片 |
| `Library.zip` | 512 MiB | `create_zip_fixture.py` 產生 |
| `Film.mp4` | 5 GiB | 一分鐘的合成影片，後半段與索引在 4 GiB 之後 |
| `Short.mp4` | 4 MiB | 同一段影片，沒有空隙 |

影片在建立映像時產生，不放進 Git。

`tools/with-test-servers.sh 指令` 建立容器、等服務就緒、執行指令，結束後停止容器。CI 與本機使用同一個指令稿，單元測試與裝置測試都適用。

## 驗收

乾淨的 Linux 電腦只需要 Docker 與 JDK 即可執行。測資實際佔用低於 50 MiB。重複執行不留下容器。只監聽 `127.0.0.1`。
