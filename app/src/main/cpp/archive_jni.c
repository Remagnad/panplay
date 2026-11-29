#include <jni.h>
#include <archive.h>
#include <archive_entry.h>

#include <dirent.h>
#include <errno.h>
#include <limits.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/stat.h>
#include <unistd.h>

#define PANARCHIVE_BUFFER_SIZE (64 * 1024)
#define PANARCHIVE_MAX_DEPTH 64

static void throw_io(JNIEnv *env, const char *message) {
    jclass exception_class = (*env)->FindClass(env, "java/io/IOException");
    if (exception_class != NULL) {
        (*env)->ThrowNew(env, exception_class, message != NULL ? message : "Archive operation failed");
    }
}

static char *join_path(const char *parent, const char *child) {
    size_t parent_len = strlen(parent);
    size_t child_len = strlen(child);
    int needs_separator = parent_len > 0 && parent[parent_len - 1] != '/';
    char *result = (char *)malloc(parent_len + (size_t)needs_separator + child_len + 1);
    if (result == NULL) return NULL;
    memcpy(result, parent, parent_len);
    if (needs_separator) result[parent_len++] = '/';
    memcpy(result + parent_len, child, child_len);
    result[parent_len + child_len] = '\0';
    return result;
}

static int safe_archive_path(const char *input, char **normalized) {
    if (input == NULL || input[0] == '\0' || input[0] == '/' || input[0] == '\\') return 0;
    size_t length = strlen(input);
    char *copy = (char *)malloc(length + 1);
    if (copy == NULL) return 0;
    memcpy(copy, input, length + 1);

    for (size_t i = 0; i < length; ++i) {
        if (copy[i] == '\\') copy[i] = '/';
        if (copy[i] == ':') {
            free(copy);
            return 0;
        }
    }

    char *segment = copy;
    for (size_t i = 0; i <= length; ++i) {
        if (copy[i] == '/' || copy[i] == '\0') {
            char saved = copy[i];
            copy[i] = '\0';
            if (strcmp(segment, "..") == 0 || strcmp(segment, ".") == 0) {
                free(copy);
                return 0;
            }
            copy[i] = saved;
            segment = copy + i + 1;
        }
    }
    *normalized = copy;
    return 1;
}

static int write_all(struct archive *writer, const void *buffer, size_t length) {
    const unsigned char *cursor = (const unsigned char *)buffer;
    size_t remaining = length;
    while (remaining > 0) {
        la_ssize_t written = archive_write_data(writer, cursor, remaining);
        if (written <= 0) return -1;
        cursor += (size_t)written;
        remaining -= (size_t)written;
    }
    return 0;
}

static int add_path(
    struct archive *writer,
    const char *source_path,
    const char *entry_path,
    int depth,
    int *skipped,
    const char *output_path
) {
    if (depth > PANARCHIVE_MAX_DEPTH) {
        ++(*skipped);
        return 0;
    }

    char resolved[PATH_MAX];
    if (realpath(source_path, resolved) != NULL && output_path != NULL &&
        strcmp(resolved, output_path) == 0) {
        return 0;
    }

    struct stat info;
    if (lstat(source_path, &info) != 0) {
        ++(*skipped);
        return 0;
    }

    struct archive_entry *entry = archive_entry_new();
    if (entry == NULL) return -1;

    archive_entry_set_pathname(entry, entry_path);
    archive_entry_set_perm(entry, (int)(info.st_mode & 0777));
    archive_entry_set_uid(entry, (int64_t)info.st_uid);
    archive_entry_set_gid(entry, (int64_t)info.st_gid);
    archive_entry_set_mtime(entry, info.st_mtime, 0);

    if (S_ISDIR(info.st_mode)) {
        archive_entry_set_filetype(entry, AE_IFDIR);
        archive_entry_set_size(entry, 0);
        int status = archive_write_header(writer, entry);
        archive_entry_free(entry);
        if (status < ARCHIVE_WARN) return -1;

        DIR *directory = opendir(source_path);
        if (directory == NULL) {
            ++(*skipped);
            return 0;
        }

        struct dirent *child;
        while ((child = readdir(directory)) != NULL) {
            if (strcmp(child->d_name, ".") == 0 || strcmp(child->d_name, "..") == 0) continue;
            char *child_source = join_path(source_path, child->d_name);
            char *child_entry = join_path(entry_path, child->d_name);
            if (child_source == NULL || child_entry == NULL) {
                free(child_source);
                free(child_entry);
                closedir(directory);
                return -1;
            }
            int child_status = add_path(writer, child_source, child_entry, depth + 1, skipped, output_path);
            free(child_source);
            free(child_entry);
            if (child_status < 0) {
                closedir(directory);
                return -1;
            }
        }
        closedir(directory);
        return 0;
    }

    if (S_ISLNK(info.st_mode)) {
        char link_target[PATH_MAX + 1];
        ssize_t link_len = readlink(source_path, link_target, PATH_MAX);
        if (link_len < 0) {
            archive_entry_free(entry);
            ++(*skipped);
            return 0;
        }
        link_target[link_len] = '\0';
        archive_entry_set_filetype(entry, AE_IFLNK);
        archive_entry_set_symlink(entry, link_target);
        archive_entry_set_size(entry, 0);
        int status = archive_write_header(writer, entry);
        archive_entry_free(entry);
        return status < ARCHIVE_WARN ? -1 : 0;
    }

    if (!S_ISREG(info.st_mode)) {
        archive_entry_free(entry);
        ++(*skipped);
        return 0;
    }

    archive_entry_set_filetype(entry, AE_IFREG);
    archive_entry_set_size(entry, (la_int64_t)info.st_size);
    int status = archive_write_header(writer, entry);
    archive_entry_free(entry);
    if (status < ARCHIVE_WARN) return -1;

    FILE *input = fopen(source_path, "rb");
    if (input == NULL) {
        ++(*skipped);
        return 0;
    }

    unsigned char buffer[PANARCHIVE_BUFFER_SIZE];
    size_t count;
    int result = 0;
    while ((count = fread(buffer, 1, sizeof(buffer), input)) > 0) {
        if (write_all(writer, buffer, count) != 0) {
            result = -1;
            break;
        }
    }
    if (ferror(input)) result = -1;
    fclose(input);
    if (archive_write_finish_entry(writer) < ARCHIVE_WARN) result = -1;
    return result;
}

JNIEXPORT jint JNICALL
Java_dev_zenithblue_panvklauncher_ContainerArchiveBackend_nativeCreateArchive(
    JNIEnv *env,
    jclass clazz,
    jstring output_path_value,
    jobjectArray source_paths,
    jstring format_value,
    jint compression_level
) {
    (void)clazz;
    if (output_path_value == NULL || source_paths == NULL || format_value == NULL) {
        throw_io(env, "Missing archive creation argument");
        return 0;
    }

    const char *output_path = (*env)->GetStringUTFChars(env, output_path_value, NULL);
    const char *format = (*env)->GetStringUTFChars(env, format_value, NULL);
    if (output_path == NULL || format == NULL) {
        if (output_path != NULL) (*env)->ReleaseStringUTFChars(env, output_path_value, output_path);
        if (format != NULL) (*env)->ReleaseStringUTFChars(env, format_value, format);
        return 0;
    }

    struct archive *writer = archive_write_new();
    int status = ARCHIVE_FATAL;
    if (writer != NULL) {
        if (strcmp(format, "7zip") == 0) {
            status = archive_write_set_format_7zip(writer);
            if (status >= ARCHIVE_WARN) {
                char level[16];
                snprintf(level, sizeof(level), "%d", (int)compression_level);
                if (archive_write_set_format_option(writer, "7zip", "compression", "lzma2") < ARCHIVE_WARN ||
                    archive_write_set_format_option(writer, "7zip", "compression-level", level) < ARCHIVE_WARN) {
                    status = ARCHIVE_FATAL;
                }
            }
        } else if (strcmp(format, "zip") == 0) {
            status = archive_write_set_format_zip(writer);
            if (status >= ARCHIVE_WARN) {
                char level[16];
                snprintf(level, sizeof(level), "%d", (int)compression_level);
                if (archive_write_set_format_option(writer, "zip", "compression", "deflate") < ARCHIVE_WARN ||
                    archive_write_set_format_option(writer, "zip", "compression-level", level) < ARCHIVE_WARN) {
                    status = ARCHIVE_FATAL;
                }
            }
        } else {
            status = ARCHIVE_FATAL;
        }
    }

    if (status >= ARCHIVE_WARN) status = archive_write_open_filename(writer, output_path);
    int skipped = 0;
    jsize source_count = (*env)->GetArrayLength(env, source_paths);
    char resolved_output[PATH_MAX];
    const char *output_real = realpath(output_path, resolved_output) != NULL ? resolved_output : output_path;

    for (jsize index = 0; status >= ARCHIVE_WARN && index < source_count; ++index) {
        jstring source_value = (jstring)(*env)->GetObjectArrayElement(env, source_paths, index);
        if (source_value == NULL) {
            ++skipped;
            continue;
        }
        const char *source_path = (*env)->GetStringUTFChars(env, source_value, NULL);
        if (source_path == NULL) {
            (*env)->DeleteLocalRef(env, source_value);
            status = ARCHIVE_FATAL;
            break;
        }
        const char *base_name = strrchr(source_path, '/');
        base_name = base_name != NULL ? base_name + 1 : source_path;
        if (base_name[0] == '\0' || add_path(writer, source_path, base_name, 0, &skipped, output_real) < 0) {
            status = ARCHIVE_FATAL;
        }
        (*env)->ReleaseStringUTFChars(env, source_value, source_path);
        (*env)->DeleteLocalRef(env, source_value);
    }

    char error_message[512] = "Could not create archive";
    if (writer != NULL && status >= ARCHIVE_WARN) {
        if (archive_write_close(writer) < ARCHIVE_WARN) status = ARCHIVE_FATAL;
        else status = ARCHIVE_OK;
    }
    if (writer != NULL && status < ARCHIVE_WARN) {
        const char *detail = archive_error_string(writer);
        if (detail != NULL) snprintf(error_message, sizeof(error_message), "%s", detail);
    }
    if (writer != NULL) archive_write_free(writer);
    if (status < ARCHIVE_WARN) unlink(output_path);

    (*env)->ReleaseStringUTFChars(env, format_value, format);
    (*env)->ReleaseStringUTFChars(env, output_path_value, output_path);

    if (status < ARCHIVE_WARN) {
        throw_io(env, error_message);
        return 0;
    }
    return (jint)skipped;
}

JNIEXPORT jint JNICALL
Java_dev_zenithblue_panvklauncher_ContainerArchiveBackend_nativeExtractArchive(
    JNIEnv *env,
    jclass clazz,
    jstring archive_path_value,
    jstring destination_path_value
) {
    (void)clazz;
    if (archive_path_value == NULL || destination_path_value == NULL) {
        throw_io(env, "Missing archive extraction argument");
        return 0;
    }

    const char *archive_path = (*env)->GetStringUTFChars(env, archive_path_value, NULL);
    const char *destination_path = (*env)->GetStringUTFChars(env, destination_path_value, NULL);
    if (archive_path == NULL || destination_path == NULL) {
        if (archive_path != NULL) (*env)->ReleaseStringUTFChars(env, archive_path_value, archive_path);
        if (destination_path != NULL) (*env)->ReleaseStringUTFChars(env, destination_path_value, destination_path);
        return 0;
    }

    char destination_real[PATH_MAX];
    if (realpath(destination_path, destination_real) == NULL) {
        (*env)->ReleaseStringUTFChars(env, archive_path_value, archive_path);
        (*env)->ReleaseStringUTFChars(env, destination_path_value, destination_path);
        throw_io(env, "Extraction destination does not exist");
        return 0;
    }

    struct archive *reader = archive_read_new();
    struct archive *disk = archive_write_disk_new();
    int failed = 0;
    int fatal = 0;
    char error_message[512] = "Could not extract archive";

    if (reader == NULL || disk == NULL) {
        fatal = 1;
    } else {
        archive_read_support_format_all(reader);
        archive_read_support_filter_all(reader);
        archive_write_disk_set_options(
            disk,
            ARCHIVE_EXTRACT_TIME |
            ARCHIVE_EXTRACT_PERM |
            ARCHIVE_EXTRACT_SECURE_NODOTDOT |
            ARCHIVE_EXTRACT_SECURE_NOABSOLUTEPATHS |
            ARCHIVE_EXTRACT_SECURE_SYMLINKS
        );

        if (archive_read_open_filename(reader, archive_path, PANARCHIVE_BUFFER_SIZE) < ARCHIVE_WARN) {
            fatal = 1;
        }

        struct archive_entry *entry;
        int read_status;
        while (!fatal && (read_status = archive_read_next_header(reader, &entry)) == ARCHIVE_OK) {
            const char *entry_name = archive_entry_pathname(entry);
            char *normalized = NULL;
            if (!safe_archive_path(entry_name, &normalized) ||
                archive_entry_symlink(entry) != NULL ||
                archive_entry_hardlink(entry) != NULL) {
                free(normalized);
                ++failed;
                archive_read_data_skip(reader);
                continue;
            }

            char *target_path = join_path(destination_real, normalized);
            free(normalized);
            if (target_path == NULL) {
                fatal = 1;
                break;
            }

            archive_entry_set_pathname(entry, target_path);
            int extract_status = archive_read_extract2(reader, entry, disk);
            free(target_path);
            if (extract_status < ARCHIVE_WARN) {
                ++failed;
                archive_read_data_skip(reader);
            }
        }

        if (!fatal && read_status != ARCHIVE_EOF) {
            fatal = 1;
        }
    }

    if (fatal) {
        const char *detail = reader != NULL ? archive_error_string(reader) : NULL;
        if (detail == NULL && disk != NULL) detail = archive_error_string(disk);
        if (detail != NULL) snprintf(error_message, sizeof(error_message), "%s", detail);
    }

    if (reader != NULL) {
        archive_read_close(reader);
        archive_read_free(reader);
    }
    if (disk != NULL) {
        archive_write_close(disk);
        archive_write_free(disk);
    }

    (*env)->ReleaseStringUTFChars(env, archive_path_value, archive_path);
    (*env)->ReleaseStringUTFChars(env, destination_path_value, destination_path);

    if (fatal) {
        throw_io(env, error_message);
        return 0;
    }
    return (jint)failed;
}
