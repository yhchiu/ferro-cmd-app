package dev.ferro.commander.core

import java.io.IOException

/**
 * Structured error codes produced by the platform-independent core layer and app storage helpers.
 * User-facing messages are translated by the UI layer using Android string resources.
 * The English text on each code is for diagnostics, logs, and stack traces.
 */
enum class ErrorCode(val english: String) {
    // General & file operations
    OPERATION_FAILED("Operation failed"),
    INVALID_FILE_NAME("Please enter a valid file name"),
    LOCATION_OFFLINE("This location is offline"),
    LOCATION_INACCESSIBLE("This location cannot be accessed"),
    ALREADY_EXISTS("Item already exists"),
    DESTINATION_EXISTS("Destination already exists"),
    CANNOT_RENAME_ROOT("Cannot rename the root directory"),
    CANNOT_MODIFY_STORAGE_ROOT("Cannot modify the storage root directory"),
    CANNOT_MODIFY_CONNECTION_ROOT("Cannot modify the connection root directory"),
    CANNOT_MODIFY_SHARE_ROOT("Cannot modify the share root directory"),
    INVALID_SELECTION("Selected items are invalid"),
    SELECT_AT_LEAST_ONE("Please select at least one item"),
    SELECTION_CONTAINS_CHILD("Do not select both a folder and its contents"),
    READ_ONLY_DESTINATION("Please choose a writable destination folder"),
    READ_ONLY_COPY_ONLY("Read-only items can only be copied"),
    SOURCE_MISSING("Source no longer exists"),
    FILE_NOT_FOUND("File not found"),
    FILE_MISSING("File no longer exists"),
    TOTAL_SIZE_TOO_LARGE("Total file size is too large"),
    DESTINATION_INSIDE_SOURCE("Destination cannot be inside the source folder"),
    DUPLICATE_SELECTED_NAMES("Selected items contain duplicate names"),
    SOURCE_CHANGED_KEPT("Source changed; original file was kept"),
    SOURCE_CHANGED_STOPPED("Source changed; transfer stopped"),
    SOURCE_CHANGED_RESELECT("Source changed; please select again"),
    SOURCE_CHANGED("Source changed"),
    SOURCE_OR_DEST_CHANGED("Source or destination file changed; overwrite stopped"),
    DEST_CHANGED_STOPPED("Destination file changed; overwrite stopped"),
    FILE_CHANGED_REFRESH("File changed; please refresh"),
    FILE_SIZE_CHANGED_REOPEN("File size changed; please reopen"),
    FILE_LENGTH_CHANGED("File length changed"),
    FILE_LENGTH_OR_INCOMPLETE("File length changed or data is incomplete"),
    SOURCE_SIZE_CHANGED("Source size changed"),
    SOURCE_INCOMPLETE("Source transfer was incomplete"),
    SOURCE_SIZE_INVALID("Source size is invalid"),
    WRITTEN_SIZE_MISMATCH("Written file size does not match"),
    DOWNLOADED_SIZE_MISMATCH("Downloaded file size does not match"),
    FOLDER_TOO_DEEP("Folder nesting is too deep"),
    CANNOT_REPLACE_SAME_OR_TYPE("Cannot overwrite the same item or an item of a different type"),
    SYMLINK_UNSUPPORTED("Symbolic links are not supported"),
    SYMLINK_IN_FOLDER("This folder contains unsupported symbolic links"),
    SYMLINK_OR_SPECIAL_UNSUPPORTED("Symbolic links or special files are not supported"),
    RENAME_UNSUPPORTED("This location does not support renaming"),
    REPLACE_UNSUPPORTED("This location does not support safe overwrite"),
    SEEK_UNSUPPORTED("This source does not support positional reads"),
    SEEK_COPY_FIRST("Cannot seek; copy or extract to a regular folder first"),
    READER_CLOSED("Reader is closed"),
    READ_OUT_OF_RANGE("Read range exceeds file size"),
    LISTING_LIMIT("Too many items or paths are too long; narrow your scope"),

    // Space, recovery, export cache, and import
    LOCAL_SPACE_LOW("Insufficient local storage; 16 MiB must remain free"),
    TEMP_FILE_NOT_FOUND("Temporary file not found"),
    TEMP_FILE_CHANGED("Temporary file changed; please check again"),
    ORIGINAL_CHANGED_MANUAL("Original item changed; please inspect manually"),
    TEMP_NOT_FILE("Temporary item is not a file"),
    DOWNLOAD_SIZE_UNKNOWN("Cannot determine download size"),
    STREAM_UNSUPPORTED("Cannot stream this item"),
    LOCAL_SPACE_NO_DOWNLOAD("Insufficient local storage to download"),
    EXPORT_CACHE_DELETE_PARTIAL("Some share cache files could not be deleted"),
    EXPORT_CACHE_LIMIT("Share cache limit is 2 GiB"),
    EXPORT_CACHE_LIMIT_USE_COPY_OR_STREAM("Share cache limit is 2 GiB; use copy or stream instead"),
    EXPORT_SPACE_OR_CACHE_LOW("Insufficient free space or share cache quota"),
    IMPORT_NAME_UNAVAILABLE("Could not get file name"),
    IMPORT_OPEN_FAILED("Could not read file"),

    // Text editor, paged viewer, and image decoding
    TEXT_TOO_LARGE("Text editor supports files up to 1 MiB"),
    TEXT_NOT_UTF8("Please choose a UTF-8 text file"),
    TEXT_BINARY_UNSUPPORTED("Cannot edit binary files"),
    TEXT_MODIFIED_SAVE_AS("Original file was modified; please use Save as"),
    VIEWER_QUERY_LENGTH("Please enter 1 to 1,024 characters"),
    VIEWER_QUERY_HEX("Please enter pairs of hex digits, e.g. 41 42"),
    IMAGE_DIMENSIONS_INVALID("Image dimensions are too large or format is unsupported"),
    IMAGE_OOM("Not enough memory to decode image; close other previews"),
    IMAGE_TOO_LARGE_OR_CHANGED("Image is too large or has changed"),
    IMAGE_INCOMPLETE("Image data is incomplete"),
    IMAGE_SIZE_CHANGED("Image size changed"),
    IMAGE_DECODE_FAILED("Could not decode image"),
    IMAGE_BITMAP_LIMIT("Decoded image exceeds memory limit"),

    // Archives and ZIP
    ARCHIVE_INSIDE_SOURCE("Cannot create an archive inside a source folder"),
    ARCHIVE_OVER_2GIB("Content exceeds 2 GiB; split into smaller archives or allow external extraction"),
    ARCHIVE_MISSING("Archive no longer exists"),
    ZIP_EMPTY("ZIP archive has no entries"),
    ARCHIVE_PATH_UNSAFE("Archive path is unsafe or nested too deeply"),
    ARCHIVE_MUST_EXTRACT("This item must be extracted first"),
    ARCHIVE_COMPRESSED_MUST_EXTRACT("Compressed items must be extracted first"),
    ARCHIVE_ENTRY_SIZE_INVALID("Entry size is invalid"),
    ARCHIVE_DUPLICATE_OR_CONFLICT("Archive contains duplicate entries or path conflicts"),
    ARCHIVE_PATH_FILE_CONFLICT("Archive folder path conflicts with a file"),
    ARCHIVE_TOO_MANY_ENTRIES("Archive contains too many entries"),
    ARCHIVE_FORMAT_UNSUPPORTED("This archive format is not supported"),
    ARCHIVE_MAX_NESTING("Up to three nested archive layers can be browsed"),
    ARCHIVE_REMOTE_NO_SEEK("Server does not support positional reads; copy the ZIP locally first"),
    ARCHIVE_LOCAL_NO_SEEK("This item cannot be read directly; copy or extract it to another folder first"),
    ARCHIVE_FOLDER_NOT_FOUND("Folder not found in archive"),
    ARCHIVE_ENTRY_NOT_FOUND("Archive entry not found"),
    ARCHIVE_EXTRACT_SIZE_LIMIT("Extracted content exceeds size limit"),
    ARCHIVE_READ_ONLY("Archives are read-only; copy items to another location"),
    ZIP_INCOMPLETE("ZIP directory or file content is incomplete"),
    ZIP_DIRECTORY_NOT_FOUND("ZIP central directory not found"),
    ZIP_INDEX_TOO_LARGE("ZIP index is too large or has too many entries"),
    ZIP_ENCRYPTED_UNSUPPORTED("Encrypted ZIP archives are not supported"),
    ZIP_SYMLINK_UNSUPPORTED("Symbolic links inside ZIP archives are not supported"),
    ZIP_UTF8_REQUIRED("ZIP file names must use UTF-8 encoding"),
    ZIP_RATIO_UNSAFE("Entry size or compression ratio exceeds safety limits"),
    ZIP_METHOD_UNSUPPORTED("This ZIP compression method is not supported"),
    ZIP_CRC_MISMATCH("ZIP entry CRC mismatch; content may be corrupted"),

    // Batch rename and search/replace
    RENAME_CANNOT_MOVE_TARGET("Cannot move to this location"),
    RENAME_DUPLICATE_TARGET("Duplicate destination name"),
    RENAME_TARGET_EXISTS("An item with the same name already exists at the destination"),
    RENAME_PATH_CONFLICT("Destination path conflicts with another item"),
    RENAME_ITEM_FAILED("Batch rename item failed"),
    RENAME_NOTHING_TO_DO("No items need to be renamed"),
    RENAME_VERIFY_FAILED("Could not verify rename result"),
    RENAME_ROLLBACK_INCOMPLETE("Could not fully roll back; show hidden files and check .ferro temporary files"),
    RENAME_EMPTY_TOKEN("Empty token"),
    RENAME_EXIF_UNAVAILABLE("Could not read EXIF date"),
    RENAME_DATE_UNAVAILABLE("Date unavailable"),
    RENAME_MISSING_BRACKET("Missing closing bracket ]"),
    RENAME_PATH_TOO_LONG("Generated path is too long"),
    RENAME_TOO_MANY_FOLDERS("Too many folder levels"),
    RENAME_NAME_TOO_LONG("Name is too long"),
    RENAME_STEP_INVALID("Counter step is invalid"),
    RENAME_REPEAT_INVALID("Repeat count must be greater than zero"),
    RENAME_LETTER_COUNTER_RANGE("Letter counter is out of range"),
    RENAME_START_INVALID("Counter start value is invalid"),
    RENAME_WIDTH_INVALID("Digits must be 1 to 32 or a"),
    RENAME_INVALID_TOKEN("Invalid token"),
    RENAME_EMPTY_SEARCH_TERM("Search term cannot be empty"),
    RENAME_INVALID_REGEX("Invalid regular expression"),
    RENAME_INVALID_GROUP_NUMBER("Invalid group number"),
    RENAME_GROUP_NOT_FOUND("Specified capture group not found"),
    RENAME_REPLACEMENT_TOO_LONG("Replacement result is too long"),

    // Remote profile, connections, and credentials
    REMOTE_HOST_INVALID("Enter only a host name or IP address"),
    REMOTE_PORT_INVALID("Port must be between 1 and 65535"),
    REMOTE_SMB_SHARE_INVALID("Enter a single share name without paths"),
    REMOTE_PATH_ABSOLUTE("Enter an absolute path starting with /"),
    REMOTE_NFS_IDS_INVALID("UID and GID must be non-negative integers"),
    REMOTE_NFS_MOUNT_PORT_INVALID("Mount port must be 1 to 65535, or leave blank to auto-detect"),
    REMOTE_USERNAME_REQUIRED("Please enter a username"),
    REMOTE_GUEST_UNSUPPORTED("This protocol does not support guest login"),
    REMOTE_FIELDS_INVALID_CHARS("Connection details contain invalid characters"),
    REMOTE_SMB_NAME_INVALID("This file name cannot be used on a Samba share"),
    REMOTE_DUPLICATE_LOCATION("This location already exists; select or edit the existing connection"),
    PROTOCOL_OPERATION_FAILED("Protocol operation failed"),
    PROTOCOL_TIMEOUT("Protocol connection timed out"),
    CONNECTION_LOST("The server cannot be reached, or the connection was lost"),
    CREDENTIAL_TOO_LARGE("Credentials exceed maximum storable size"),
    CREDENTIAL_DECRYPT_FAILED("Could not decrypt credentials; clear saved credentials and re-enter them"),
    CREDENTIAL_SAVE_FAILED("Could not save credentials securely; check screen lock and storage"),
    CREDENTIAL_REMOVE_FAILED("Could not clear credentials; please try again"),
    CREDENTIAL_UNLOCK_FAILED("Failed to unlock credentials"),
    CREDENTIAL_NOT_UNLOCKED("Credentials were not unlocked; ensure a screen lock is set and try again"),

    // Samba / SMB
    SMB_GUEST_ONLY("Server only allows guest access; check your account or use guest login"),
    SMB_NOT_DISK_SHARE("This share is not a file folder"),
    SMB_UNSUPPORTED_LINK("This shared folder contains unsupported links"),
    SMB_GUEST_SIGNING("Cannot create a signed connection as guest; check username and password"),
    SMB_LOGON_FAILURE("Sign-in failed; check username, password, and domain"),
    SMB_ACCESS_DENIED("Samba access denied; check credentials and share permissions"),
    SMB_SHARE_NOT_FOUND("Shared folder not found; check the share name"),
    SMB_NAME_COLLISION("An item with the same name already exists in the share"),
    SMB_SHARING_VIOLATION("File is in use by another program"),
    SMB_DISK_FULL("Shared storage is full"),
    SMB_OPERATION_FAILED("Samba operation failed; check files, permissions, or reconnect"),
    SMB_CONNECT_FAILED("Could not connect to Samba; check network, host, port, and credentials"),

    // SFTP
    SFTP_NO_SPACE("SFTP storage or quota exceeded"),
    SFTP_HOST_KEY_REQUIRED("Verify the SFTP host fingerprint first"),
    SFTP_KEY_REQUIRED("Please import an SFTP private key first"),
    SFTP_KEY_PARSE_FAILED("Could not read SFTP private key; check format and passphrase"),
    SFTP_KEY_READ_FAILED("Could not read private key"),
    SFTP_KEY_SIZE_INVALID("Private key cannot be empty; maximum size is 128 KiB"),
    SFTP_KEY_AUTH_FAILED("SFTP private key sign-in failed; check username and authorized public key"),
    SFTP_HOST_KEY_MISMATCH("SFTP host fingerprint mismatch; connection rejected"),
    SFTP_AUTH_FAILED("SFTP sign-in failed; check username, password, and server settings"),

    // FTP
    FTP_LISTING_UNSUPPORTED("FTP directory format is unsupported; operation stopped"),
    FTP_LISTING_LINE_TOO_LONG("FTP directory entry is too long"),
    FTP_REQUIRES_MLSD("This FTP directory format requires MLSD support"),
    FTP_CWD_FAILED("FTP could not enter folder"),
    FTP_LIST_FAILED("FTP could not list folder"),
    FTP_LIST_INCOMPLETE("FTP directory listing did not complete"),
    FTP_PASSWORD_INVALID_CHARS("FTP password contains invalid characters"),
    FTP_REJECTED("FTP server rejected the operation; check path and permissions"),
    FTP_AUTH_FAILED("FTP sign-in failed; check username and password"),
    FTP_NO_SEEK("FTP server does not support positional reads; copy locally first"),
    FTP_READ_FAILED("FTP could not read file"),
    FTP_NO_SPACE("FTP storage or quota exceeded"),
    FTP_UPLOAD_FAILED("FTP could not complete upload; check path and permissions"),

    // NFS
    NFS_NAME_TOO_LONG("NFS path or file name is too long"),
    NFS_BAD_RESPONSE("Invalid NFS response format"),
    NFS_BAD_SIZE("Invalid NFS response size"),
    NFS_ACCESS_DENIED("NFS access denied; check export settings, source port restrictions, and UID/GID"),
    NFS_NOT_FOUND("NFS path not found"),
    NFS_NO_SPACE("NFS storage or quota exceeded"),
    NFS_READ_ONLY("This NFS location is read-only"),
    NFS_STALE_HANDLE("NFS file handle expired; please reconnect"),
    NFS_FAILED("NFS operation failed"),
    NFS_RESPONSE_TOO_LARGE("NFS response exceeded limit"),
    NFS_TOO_MANY_FRAGMENTS("Too many NFS response fragments"),
    NFS_RPC_REJECTED("NFS server rejected the RPC request"),
    NFS_PROC_UNSUPPORTED("Server does not support this NFSv3 procedure"),
    NFS_MOUNT_PORT_FAILED("Could not query NFSv3 mount port; check rpcbind or specify the mount port manually"),
    NFS_AUTH_SYS_UNSUPPORTED("NFS export does not support AUTH_SYS"),
    NFS_INVALID_PATH("Invalid NFS path"),
}

data class ErrorDetail(
    val code: ErrorCode,
    val args: List<Any> = emptyList(),
) {
    constructor(code: ErrorCode, vararg args: Any) : this(code, args.toList())

    fun debugMessage(): String {
        if (args.isEmpty()) return code.english
        val rendered = args.joinToString(", ") { arg ->
            if (arg is ErrorDetail) arg.debugMessage() else arg.toString()
        }
        return "${code.english} ($rendered)"
    }
}

open class StorageError(
    val detail: ErrorDetail,
    cause: Throwable? = null,
) : IOException(detail.debugMessage(), cause) {
    val code: ErrorCode get() = detail.code

    constructor(code: ErrorCode, vararg args: Any, cause: Throwable? = null) :
        this(ErrorDetail(code, args.toList()), cause)
}

/** The network failed, and not the operation. Another connection may do better. */
class ConnectionLost(code: ErrorCode, vararg args: Any) : StorageError(code, *args)
