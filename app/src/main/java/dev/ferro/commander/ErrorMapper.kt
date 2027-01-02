package dev.ferro.commander

import androidx.annotation.StringRes
import dev.ferro.commander.core.ErrorCode
import dev.ferro.commander.core.ErrorDetail
import dev.ferro.commander.core.ListFormat
import dev.ferro.commander.core.Order
import dev.ferro.commander.core.SelectionScope
import dev.ferro.commander.core.StorageError
import java.io.IOException

@StringRes
fun ErrorCode.stringRes(): Int = when (this) {
    ErrorCode.OPERATION_FAILED -> R.string.err_operation_failed
    ErrorCode.INVALID_FILE_NAME -> R.string.err_invalid_file_name
    ErrorCode.LOCATION_OFFLINE -> R.string.err_location_offline
    ErrorCode.LOCATION_INACCESSIBLE -> R.string.err_location_inaccessible
    ErrorCode.ALREADY_EXISTS -> R.string.err_already_exists
    ErrorCode.DESTINATION_EXISTS -> R.string.err_destination_exists
    ErrorCode.CANNOT_RENAME_ROOT -> R.string.err_cannot_rename_root
    ErrorCode.CANNOT_MODIFY_STORAGE_ROOT -> R.string.err_cannot_modify_storage_root
    ErrorCode.CANNOT_MODIFY_CONNECTION_ROOT -> R.string.err_cannot_modify_connection_root
    ErrorCode.CANNOT_MODIFY_SHARE_ROOT -> R.string.err_cannot_modify_share_root
    ErrorCode.INVALID_SELECTION -> R.string.err_invalid_selection
    ErrorCode.SELECT_AT_LEAST_ONE -> R.string.err_select_at_least_one
    ErrorCode.SELECTION_CONTAINS_CHILD -> R.string.err_selection_contains_child
    ErrorCode.READ_ONLY_DESTINATION -> R.string.err_read_only_destination
    ErrorCode.READ_ONLY_COPY_ONLY -> R.string.err_read_only_copy_only
    ErrorCode.SOURCE_MISSING -> R.string.err_source_missing
    ErrorCode.FILE_NOT_FOUND -> R.string.err_file_not_found
    ErrorCode.FILE_MISSING -> R.string.err_file_missing
    ErrorCode.TOTAL_SIZE_TOO_LARGE -> R.string.err_total_size_too_large
    ErrorCode.DESTINATION_INSIDE_SOURCE -> R.string.err_destination_inside_source
    ErrorCode.DUPLICATE_SELECTED_NAMES -> R.string.err_duplicate_selected_names
    ErrorCode.SOURCE_CHANGED_KEPT -> R.string.err_source_changed_kept
    ErrorCode.SOURCE_CHANGED_STOPPED -> R.string.err_source_changed_stopped
    ErrorCode.SOURCE_CHANGED_RESELECT -> R.string.err_source_changed_reselect
    ErrorCode.SOURCE_CHANGED -> R.string.err_source_changed
    ErrorCode.SOURCE_OR_DEST_CHANGED -> R.string.err_source_or_dest_changed
    ErrorCode.DEST_CHANGED_STOPPED -> R.string.err_dest_changed_stopped
    ErrorCode.FILE_CHANGED_REFRESH -> R.string.err_file_changed_refresh
    ErrorCode.FILE_SIZE_CHANGED_REOPEN -> R.string.err_file_size_changed_reopen
    ErrorCode.FILE_LENGTH_CHANGED -> R.string.err_file_length_changed
    ErrorCode.FILE_LENGTH_OR_INCOMPLETE -> R.string.err_file_length_or_incomplete
    ErrorCode.SOURCE_SIZE_CHANGED -> R.string.err_source_size_changed
    ErrorCode.SOURCE_INCOMPLETE -> R.string.err_source_incomplete
    ErrorCode.SOURCE_SIZE_INVALID -> R.string.err_source_size_invalid
    ErrorCode.WRITTEN_SIZE_MISMATCH -> R.string.err_written_size_mismatch
    ErrorCode.DOWNLOADED_SIZE_MISMATCH -> R.string.err_downloaded_size_mismatch
    ErrorCode.FOLDER_TOO_DEEP -> R.string.err_folder_too_deep
    ErrorCode.CANNOT_REPLACE_SAME_OR_TYPE -> R.string.err_cannot_replace_same_or_type
    ErrorCode.SYMLINK_UNSUPPORTED -> R.string.err_symlink_unsupported
    ErrorCode.SYMLINK_IN_FOLDER -> R.string.err_symlink_in_folder
    ErrorCode.SYMLINK_OR_SPECIAL_UNSUPPORTED -> R.string.err_symlink_or_special_unsupported
    ErrorCode.RENAME_UNSUPPORTED -> R.string.err_rename_unsupported
    ErrorCode.REPLACE_UNSUPPORTED -> R.string.err_replace_unsupported
    ErrorCode.SEEK_UNSUPPORTED -> R.string.err_seek_unsupported
    ErrorCode.SEEK_COPY_FIRST -> R.string.err_seek_copy_first
    ErrorCode.READER_CLOSED -> R.string.err_reader_closed
    ErrorCode.READ_OUT_OF_RANGE -> R.string.err_read_out_of_range
    ErrorCode.LISTING_LIMIT -> R.string.err_listing_limit

    ErrorCode.LOCAL_SPACE_LOW -> R.string.err_local_space_low
    ErrorCode.TEMP_FILE_NOT_FOUND -> R.string.err_temp_file_not_found
    ErrorCode.TEMP_FILE_CHANGED -> R.string.err_temp_file_changed
    ErrorCode.ORIGINAL_CHANGED_MANUAL -> R.string.err_original_changed_manual
    ErrorCode.TEMP_NOT_FILE -> R.string.err_temp_not_file
    ErrorCode.DOWNLOAD_SIZE_UNKNOWN -> R.string.err_download_size_unknown
    ErrorCode.STREAM_UNSUPPORTED -> R.string.err_stream_unsupported
    ErrorCode.LOCAL_SPACE_NO_DOWNLOAD -> R.string.err_local_space_no_download
    ErrorCode.EXPORT_CACHE_DELETE_PARTIAL -> R.string.err_export_cache_delete_partial
    ErrorCode.EXPORT_CACHE_LIMIT -> R.string.err_export_cache_limit
    ErrorCode.EXPORT_CACHE_LIMIT_USE_COPY_OR_STREAM -> R.string.err_export_cache_limit_use_copy_or_stream
    ErrorCode.EXPORT_SPACE_OR_CACHE_LOW -> R.string.err_export_space_or_cache_low
    ErrorCode.IMPORT_NAME_UNAVAILABLE -> R.string.err_import_name_unavailable
    ErrorCode.IMPORT_OPEN_FAILED -> R.string.err_import_open_failed

    ErrorCode.TEXT_TOO_LARGE -> R.string.err_text_too_large
    ErrorCode.TEXT_NOT_UTF8 -> R.string.err_text_not_utf8
    ErrorCode.TEXT_BINARY_UNSUPPORTED -> R.string.err_text_binary_unsupported
    ErrorCode.TEXT_MODIFIED_SAVE_AS -> R.string.err_text_modified_save_as
    ErrorCode.VIEWER_QUERY_LENGTH -> R.string.err_viewer_query_length
    ErrorCode.VIEWER_QUERY_HEX -> R.string.err_viewer_query_hex
    ErrorCode.IMAGE_DIMENSIONS_INVALID -> R.string.err_image_dimensions_invalid
    ErrorCode.IMAGE_OOM -> R.string.err_image_oom
    ErrorCode.IMAGE_TOO_LARGE_OR_CHANGED -> R.string.err_image_too_large_or_changed
    ErrorCode.IMAGE_INCOMPLETE -> R.string.err_image_incomplete
    ErrorCode.IMAGE_SIZE_CHANGED -> R.string.err_image_size_changed
    ErrorCode.IMAGE_DECODE_FAILED -> R.string.err_image_decode_failed
    ErrorCode.IMAGE_BITMAP_LIMIT -> R.string.err_image_bitmap_limit

    ErrorCode.ARCHIVE_INSIDE_SOURCE -> R.string.err_archive_inside_source
    ErrorCode.ARCHIVE_OVER_2GIB -> R.string.err_archive_over_2gib
    ErrorCode.ARCHIVE_MISSING -> R.string.err_archive_missing
    ErrorCode.ZIP_EMPTY -> R.string.err_zip_empty
    ErrorCode.ARCHIVE_PATH_UNSAFE -> R.string.err_archive_path_unsafe
    ErrorCode.ARCHIVE_MUST_EXTRACT -> R.string.err_archive_must_extract
    ErrorCode.ARCHIVE_COMPRESSED_MUST_EXTRACT -> R.string.err_archive_compressed_must_extract
    ErrorCode.ARCHIVE_ENTRY_SIZE_INVALID -> R.string.err_archive_entry_size_invalid
    ErrorCode.ARCHIVE_DUPLICATE_OR_CONFLICT -> R.string.err_archive_duplicate_or_conflict
    ErrorCode.ARCHIVE_PATH_FILE_CONFLICT -> R.string.err_archive_path_file_conflict
    ErrorCode.ARCHIVE_TOO_MANY_ENTRIES -> R.string.err_archive_too_many_entries
    ErrorCode.ARCHIVE_FORMAT_UNSUPPORTED -> R.string.err_archive_format_unsupported
    ErrorCode.ARCHIVE_MAX_NESTING -> R.string.err_archive_max_nesting
    ErrorCode.ARCHIVE_REMOTE_NO_SEEK -> R.string.err_archive_remote_no_seek
    ErrorCode.ARCHIVE_LOCAL_NO_SEEK -> R.string.err_archive_local_no_seek
    ErrorCode.ARCHIVE_FOLDER_NOT_FOUND -> R.string.err_archive_folder_not_found
    ErrorCode.ARCHIVE_ENTRY_NOT_FOUND -> R.string.err_archive_entry_not_found
    ErrorCode.ARCHIVE_EXTRACT_SIZE_LIMIT -> R.string.err_archive_extract_size_limit
    ErrorCode.ARCHIVE_READ_ONLY -> R.string.err_archive_read_only
    ErrorCode.ZIP_INCOMPLETE -> R.string.err_zip_incomplete
    ErrorCode.ZIP_DIRECTORY_NOT_FOUND -> R.string.err_zip_directory_not_found
    ErrorCode.ZIP_INDEX_TOO_LARGE -> R.string.err_zip_index_too_large
    ErrorCode.ZIP_ENCRYPTED_UNSUPPORTED -> R.string.err_zip_encrypted_unsupported
    ErrorCode.ZIP_SYMLINK_UNSUPPORTED -> R.string.err_zip_symlink_unsupported
    ErrorCode.ZIP_UTF8_REQUIRED -> R.string.err_zip_utf8_required
    ErrorCode.ZIP_RATIO_UNSAFE -> R.string.err_zip_ratio_unsafe
    ErrorCode.ZIP_METHOD_UNSUPPORTED -> R.string.err_zip_method_unsupported
    ErrorCode.ZIP_CRC_MISMATCH -> R.string.err_zip_crc_mismatch

    ErrorCode.RENAME_CANNOT_MOVE_TARGET -> R.string.err_rename_cannot_move_target
    ErrorCode.RENAME_DUPLICATE_TARGET -> R.string.err_rename_duplicate_target
    ErrorCode.RENAME_TARGET_EXISTS -> R.string.err_rename_target_exists
    ErrorCode.RENAME_PATH_CONFLICT -> R.string.err_rename_path_conflict
    ErrorCode.RENAME_ITEM_FAILED -> R.string.err_rename_item_failed
    ErrorCode.RENAME_NOTHING_TO_DO -> R.string.err_rename_nothing_to_do
    ErrorCode.RENAME_VERIFY_FAILED -> R.string.err_rename_verify_failed
    ErrorCode.RENAME_ROLLBACK_INCOMPLETE -> R.string.err_rename_rollback_incomplete
    ErrorCode.RENAME_EMPTY_TOKEN -> R.string.err_rename_empty_token
    ErrorCode.RENAME_EXIF_UNAVAILABLE -> R.string.err_rename_exif_unavailable
    ErrorCode.RENAME_DATE_UNAVAILABLE -> R.string.err_rename_date_unavailable
    ErrorCode.RENAME_MISSING_BRACKET -> R.string.err_rename_missing_bracket
    ErrorCode.RENAME_PATH_TOO_LONG -> R.string.err_rename_path_too_long
    ErrorCode.RENAME_TOO_MANY_FOLDERS -> R.string.err_rename_too_many_folders
    ErrorCode.RENAME_NAME_TOO_LONG -> R.string.err_rename_name_too_long
    ErrorCode.RENAME_STEP_INVALID -> R.string.err_rename_step_invalid
    ErrorCode.RENAME_REPEAT_INVALID -> R.string.err_rename_repeat_invalid
    ErrorCode.RENAME_LETTER_COUNTER_RANGE -> R.string.err_rename_letter_counter_range
    ErrorCode.RENAME_START_INVALID -> R.string.err_rename_start_invalid
    ErrorCode.RENAME_WIDTH_INVALID -> R.string.err_rename_width_invalid
    ErrorCode.RENAME_INVALID_TOKEN -> R.string.err_rename_invalid_token
    ErrorCode.RENAME_EMPTY_SEARCH_TERM -> R.string.err_rename_empty_search_term
    ErrorCode.RENAME_INVALID_REGEX -> R.string.err_rename_invalid_regex
    ErrorCode.RENAME_INVALID_GROUP_NUMBER -> R.string.err_rename_invalid_group_number
    ErrorCode.RENAME_GROUP_NOT_FOUND -> R.string.err_rename_group_not_found
    ErrorCode.RENAME_REPLACEMENT_TOO_LONG -> R.string.err_rename_replacement_too_long

    ErrorCode.REMOTE_HOST_INVALID -> R.string.err_remote_host_invalid
    ErrorCode.REMOTE_PORT_INVALID -> R.string.err_remote_port_invalid
    ErrorCode.REMOTE_SMB_SHARE_INVALID -> R.string.err_remote_smb_share_invalid
    ErrorCode.REMOTE_PATH_ABSOLUTE -> R.string.err_remote_path_absolute
    ErrorCode.REMOTE_NFS_IDS_INVALID -> R.string.err_remote_nfs_ids_invalid
    ErrorCode.REMOTE_NFS_MOUNT_PORT_INVALID -> R.string.err_remote_nfs_mount_port_invalid
    ErrorCode.REMOTE_USERNAME_REQUIRED -> R.string.err_remote_username_required
    ErrorCode.REMOTE_GUEST_UNSUPPORTED -> R.string.err_remote_guest_unsupported
    ErrorCode.REMOTE_FIELDS_INVALID_CHARS -> R.string.err_remote_fields_invalid_chars
    ErrorCode.REMOTE_SMB_NAME_INVALID -> R.string.err_remote_smb_name_invalid
    ErrorCode.REMOTE_DUPLICATE_LOCATION -> R.string.err_remote_duplicate_location
    ErrorCode.PROTOCOL_OPERATION_FAILED -> R.string.err_protocol_operation_failed
    ErrorCode.PROTOCOL_TIMEOUT -> R.string.err_protocol_timeout
    ErrorCode.CONNECTION_LOST -> R.string.err_connection_lost
    ErrorCode.CREDENTIAL_TOO_LARGE -> R.string.err_credential_too_large
    ErrorCode.CREDENTIAL_DECRYPT_FAILED -> R.string.err_credential_decrypt_failed
    ErrorCode.CREDENTIAL_SAVE_FAILED -> R.string.err_credential_save_failed
    ErrorCode.CREDENTIAL_REMOVE_FAILED -> R.string.err_credential_remove_failed
    ErrorCode.CREDENTIAL_UNLOCK_FAILED -> R.string.err_credential_unlock_failed
    ErrorCode.CREDENTIAL_NOT_UNLOCKED -> R.string.err_credential_not_unlocked

    ErrorCode.SMB_GUEST_ONLY -> R.string.err_smb_guest_only
    ErrorCode.SMB_NOT_DISK_SHARE -> R.string.err_smb_not_disk_share
    ErrorCode.SMB_UNSUPPORTED_LINK -> R.string.err_smb_unsupported_link
    ErrorCode.SMB_GUEST_SIGNING -> R.string.err_smb_guest_signing
    ErrorCode.SMB_LOGON_FAILURE -> R.string.err_smb_logon_failure
    ErrorCode.SMB_ACCESS_DENIED -> R.string.err_smb_access_denied
    ErrorCode.SMB_SHARE_NOT_FOUND -> R.string.err_smb_share_not_found
    ErrorCode.SMB_NAME_COLLISION -> R.string.err_smb_name_collision
    ErrorCode.SMB_SHARING_VIOLATION -> R.string.err_smb_sharing_violation
    ErrorCode.SMB_DISK_FULL -> R.string.err_smb_disk_full
    ErrorCode.SMB_OPERATION_FAILED -> R.string.err_smb_operation_failed
    ErrorCode.SMB_CONNECT_FAILED -> R.string.err_smb_connect_failed

    ErrorCode.SFTP_NO_SPACE -> R.string.err_sftp_no_space
    ErrorCode.SFTP_HOST_KEY_REQUIRED -> R.string.err_sftp_host_key_required
    ErrorCode.SFTP_KEY_REQUIRED -> R.string.err_sftp_key_required
    ErrorCode.SFTP_KEY_PARSE_FAILED -> R.string.err_sftp_key_parse_failed
    ErrorCode.SFTP_KEY_READ_FAILED -> R.string.err_sftp_key_read_failed
    ErrorCode.SFTP_KEY_SIZE_INVALID -> R.string.err_sftp_key_size_invalid
    ErrorCode.SFTP_KEY_AUTH_FAILED -> R.string.err_sftp_key_auth_failed
    ErrorCode.SFTP_HOST_KEY_MISMATCH -> R.string.err_sftp_host_key_mismatch
    ErrorCode.SFTP_AUTH_FAILED -> R.string.err_sftp_auth_failed

    ErrorCode.FTP_LISTING_UNSUPPORTED -> R.string.err_ftp_listing_unsupported
    ErrorCode.FTP_LISTING_LINE_TOO_LONG -> R.string.err_ftp_listing_line_too_long
    ErrorCode.FTP_REQUIRES_MLSD -> R.string.err_ftp_requires_mlsd
    ErrorCode.FTP_CWD_FAILED -> R.string.err_ftp_cwd_failed
    ErrorCode.FTP_LIST_FAILED -> R.string.err_ftp_list_failed
    ErrorCode.FTP_LIST_INCOMPLETE -> R.string.err_ftp_list_incomplete
    ErrorCode.FTP_PASSWORD_INVALID_CHARS -> R.string.err_ftp_password_invalid_chars
    ErrorCode.FTP_REJECTED -> R.string.err_ftp_rejected
    ErrorCode.FTP_AUTH_FAILED -> R.string.err_ftp_auth_failed
    ErrorCode.FTP_NO_SEEK -> R.string.err_ftp_no_seek
    ErrorCode.FTP_READ_FAILED -> R.string.err_ftp_read_failed
    ErrorCode.FTP_NO_SPACE -> R.string.err_ftp_no_space
    ErrorCode.FTP_UPLOAD_FAILED -> R.string.err_ftp_upload_failed

    ErrorCode.NFS_NAME_TOO_LONG -> R.string.err_nfs_name_too_long
    ErrorCode.NFS_BAD_RESPONSE -> R.string.err_nfs_bad_response
    ErrorCode.NFS_BAD_SIZE -> R.string.err_nfs_bad_size
    ErrorCode.NFS_ACCESS_DENIED -> R.string.err_nfs_access_denied
    ErrorCode.NFS_NOT_FOUND -> R.string.err_nfs_not_found
    ErrorCode.NFS_NO_SPACE -> R.string.err_nfs_no_space
    ErrorCode.NFS_READ_ONLY -> R.string.err_nfs_read_only
    ErrorCode.NFS_STALE_HANDLE -> R.string.err_nfs_stale_handle
    ErrorCode.NFS_FAILED -> R.string.err_nfs_failed
    ErrorCode.NFS_RESPONSE_TOO_LARGE -> R.string.err_nfs_response_too_large
    ErrorCode.NFS_TOO_MANY_FRAGMENTS -> R.string.err_nfs_too_many_fragments
    ErrorCode.NFS_RPC_REJECTED -> R.string.err_nfs_rpc_rejected
    ErrorCode.NFS_PROC_UNSUPPORTED -> R.string.err_nfs_proc_unsupported
    ErrorCode.NFS_MOUNT_PORT_FAILED -> R.string.err_nfs_mount_port_failed
    ErrorCode.NFS_AUTH_SYS_UNSUPPORTED -> R.string.err_nfs_auth_sys_unsupported
    ErrorCode.NFS_INVALID_PATH -> R.string.err_nfs_invalid_path
}

fun ErrorDetail.toUiText(): UiText = UiText.Resource(
    code.stringRes(),
    args.map { if (it is ErrorDetail) it.toUiText() else it },
)

fun describeUiText(e: Exception): UiText = when (e) {
    is StorageError -> e.detail.toUiText()
    is SecurityException -> UiText.Resource(R.string.err_permission_denied)
    is IOException -> if (generateSequence<Throwable>(e) { it.cause }.any {
        it.message?.contains("ENOSPC") == true || it.message?.contains("No space left") == true
    }) UiText.Resource(R.string.err_local_space_stopped)
    else UiText.Resource(R.string.err_io_failed)
    else -> UiText.Resource(R.string.err_unknown_retry)
}

@StringRes
fun Order.labelRes(): Int = when (this) {
    Order.Name -> R.string.sort_name
    Order.Modified -> R.string.sort_modified
    Order.Size -> R.string.sort_size
    Order.Type -> R.string.sort_type
}

@StringRes
fun ListFormat.labelRes(): Int = when (this) {
    ListFormat.Simple -> R.string.list_format_simple
    ListFormat.Detailed -> R.string.list_format_detailed
}

@StringRes
fun SelectionScope.labelRes(): Int = when (this) {
    SelectionScope.Both -> R.string.selection_scope_both
    SelectionScope.Files -> R.string.selection_scope_files
    SelectionScope.Folders -> R.string.selection_scope_folders
}
