// SPDX-License-Identifier: GPL-3.0-only
// Clocarmus JNI adapter. No Symphony/Metaphony source is incorporated.
#include <jni.h>
#include <unistd.h>
#include <sys/stat.h>
#include <cerrno>
#include <algorithm>
#include <limits>
#include <memory>
#include <stdexcept>
#include <vector>
#include <tiostream.h>
#include <tpropertymap.h>
#include <tvariant.h>
#include <fileref.h>
#include <tag.h>
#include <oggflacfile.h>
#include <oggpageheader.h>
#include <cstring>
#include <string>
#include <utility>

namespace {
// Borrow the caller's read-only descriptor. pread64 preserves its offset and
// bounds all reads to the AssetFileDescriptor slice (including APK assets).
class ReadStream final : public TagLib::IOStream {
public:
    ReadStream(int fd, int64_t start, int64_t length, std::string hint) :
        fd_(fd), start_(start), length_(length), hint_(std::move(hint)) {
        if(start < 0 || length < 0 || start > std::numeric_limits<int64_t>::max() - length)
            throw std::runtime_error("Invalid file slice");
    }
    TagLib::FileName name() const override { return hint_.c_str(); }
    void setFormatHint(const char *hint) { hint_ = hint; }
    TagLib::ByteVector readBlock(size_t requested) override {
        const auto remaining = position_ < length_ ? length_ - position_ : 0;
        const auto count = static_cast<size_t>(std::min<uint64_t>(requested, remaining));
        if(count > 32 * 1024 * 1024) throw std::runtime_error("Metadata block too large");
        TagLib::ByteVector bytes(count, 0);
        size_t done = 0;
        while(done < count) {
            const auto read = pread64(fd_, bytes.data() + done, count - done, start_ + position_ + done);
            if(read < 0 && errno == EINTR) continue;
            if(read < 0) throw std::runtime_error("Could not read metadata");
            if(read == 0) break;
            done += static_cast<size_t>(read);
        }
        position_ += done;
        bytes.resize(done);
        return bytes;
    }
    void writeBlock(const TagLib::ByteVector &) override { throw std::runtime_error("Read only"); }
    void insert(const TagLib::ByteVector &, TagLib::offset_t, size_t) override { throw std::runtime_error("Read only"); }
    void removeBlock(TagLib::offset_t, size_t) override { throw std::runtime_error("Read only"); }
    void truncate(TagLib::offset_t) override { throw std::runtime_error("Read only"); }
    bool readOnly() const override { return true; }
    bool isOpen() const override { return true; }
    void seek(TagLib::offset_t offset, Position origin) override {
        const int64_t base = origin == Beginning ? 0 : origin == Current ? position_ : length_;
        if(offset < -base || offset > std::numeric_limits<int64_t>::max() - base)
            throw std::runtime_error("Invalid seek");
        position_ = base + offset;
    }
    TagLib::offset_t tell() const override { return position_; }
    TagLib::offset_t length() override { return length_; }
private:
    int fd_;
    int64_t start_, length_, position_ = 0;
    std::string hint_;
};

jstring javaString(JNIEnv *env, const TagLib::String &value) {
    // JNI NewStringUTF accepts modified UTF-8, not TagLib's UTF-8. UTF-16 keeps
    // emoji, supplementary characters and embedded NULs intact.
    const auto bytes = value.data(TagLib::String::UTF16BE);
    std::vector<jchar> chars(bytes.size() / 2);
    for(size_t i = 0; i < chars.size(); ++i)
        chars[i] = (static_cast<unsigned char>(bytes[2 * i]) << 8) | static_cast<unsigned char>(bytes[2 * i + 1]);
    return env->NewString(chars.data(), static_cast<jsize>(chars.size()));
}
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_example_clocarmus_library_TagLibReader_readNative(
    JNIEnv *env, jobject, jint fd, jlong start, jlong length, jstring extension, jobject result) {
    try {
        struct stat status {};
        if(fstat(fd, &status) != 0 || !S_ISREG(status.st_mode)) return JNI_FALSE;
        if(start < 0 || start > status.st_size) return JNI_FALSE;
        if(length < 0) length = status.st_size - start;
        if(length > status.st_size - start) return JNI_FALSE;
        // Use content detection, including unknown/misleading filename suffixes.
        // TagLib's tracker families have extension-only resolvers. Validate those
        // hints here too; a stream name must never turn into a raw-path open.
        std::string hint;
        if(extension) {
            const char *value = env->GetStringUTFChars(extension, nullptr);
            if(!value) return JNI_FALSE;
            for(const auto *allowed : {"mod", "module", "nst", "wow", "s3m", "it", "xm"}) {
                if(std::strcmp(value, allowed) == 0) { hint = std::string("audio.") + allowed; break; }
            }
            env->ReleaseStringUTFChars(extension, value);
        }
        ReadStream stream(fd, start, length, std::move(hint));
        // FileRef tests standalone FLAC before Matroska and its FLAC probe
        // searches inside the header. Embedded FLAC can therefore win over
        // the enclosing container. Prefer an unambiguous EBML signature.
        const auto header = stream.readBlock(4);
        stream.seek(0, TagLib::IOStream::Beginning);
        if(header == TagLib::ByteVector("\x1A\x45\xDF\xA3", 4))
            stream.setFormatHint("audio.mka");
        // FileRef borrows stream and owns its detected File. Accurate preserves
        // VBR duration behavior. Never call save()/write APIs.
        TagLib::FileRef reference(&stream, true, TagLib::AudioProperties::Accurate);
        auto *file = reference.file();
        // Trackers have no meaningful sample rate; channels still distinguish
        // audio from e.g. a video-only MP4 container or a tag-only MPEG file.
        if(reference.isNull() || !file || !file->isValid() || !file->audioProperties() || file->audioProperties()->channels() <= 0)
            return JNI_FALSE;
        const auto klass = env->GetObjectClass(result);
        const auto put = env->GetMethodID(klass, "putTag", "(Ljava/lang/String;Ljava/lang/String;)V");
        if(env->ExceptionCheck()) { env->DeleteLocalRef(klass); return JNI_FALSE; }
        const auto duration = env->GetMethodID(klass, "setDurationSeconds", "(I)V");
        if(env->ExceptionCheck()) { env->DeleteLocalRef(klass); return JNI_FALSE; }
        const auto artwork = env->GetMethodID(klass, "setArtwork", "([B)V");
        if(env->ExceptionCheck()) { env->DeleteLocalRef(klass); return JNI_FALSE; }
        auto tags = file->properties();
        // Some containers expose a title outside the property map (Matroska's
        // SegmentInfo title, for example). Keep mapped multi-value tags first.
        if(const auto *tag = file->tag()) {
            if(!tags.contains("TITLE") && !tag->title().isEmpty())
                tags["TITLE"].append(tag->title());
        }
        for(const auto *key : {"TITLE", "ARTIST", "ALBUM", "ALBUMARTIST", "DATE", "RELEASEDATE",
                              "TRACKNUMBER", "DISCNUMBER", "GENRE", "COMPOSER"}) {
            const auto found = tags.find(key);
            if(found == tags.end()) continue;
            const auto jKey = javaString(env, TagLib::String(key));
            if(env->ExceptionCheck()) { env->DeleteLocalRef(klass); return JNI_FALSE; }
            for(const auto &value : found->second) {
                const auto jValue = javaString(env, value);
                if(!env->ExceptionCheck()) env->CallVoidMethod(result, put, jKey, jValue);
                env->DeleteLocalRef(jValue);
                if(env->ExceptionCheck()) break;
            }
            env->DeleteLocalRef(jKey);
            if(env->ExceptionCheck()) { env->DeleteLocalRef(klass); return JNI_FALSE; }
        }
        auto seconds = file->audioProperties()->lengthInSeconds();
        // Streaming Ogg FLAC encoders may leave STREAMINFO's sample count at
        // zero. Its final Ogg granule still gives the total PCM sample count.
        if(seconds == 0) {
            if(auto *oggFlac = dynamic_cast<TagLib::Ogg::FLAC::File *>(file)) {
                const auto *last = oggFlac->lastPageHeader();
                const auto rate = file->audioProperties()->sampleRate();
                if(last && last->isValid() && rate > 0) {
                    const auto samples = last->absoluteGranularPosition();
                    if(samples > 0)
                        seconds = static_cast<int>(std::min<int64_t>(samples / rate, std::numeric_limits<int>::max()));
                }
            }
        }
        env->CallVoidMethod(result, duration, seconds);
        if(env->ExceptionCheck()) { env->DeleteLocalRef(klass); return JNI_FALSE; }
        const auto pictures = file->complexProperties("PICTURE");
        if(!pictures.isEmpty() && !env->ExceptionCheck()) {
            const auto data = pictures.front()["data"].toByteVector();
            if(!data.isEmpty() && data.size() <= 32 * 1024 * 1024) {
                const auto bytes = env->NewByteArray(static_cast<jsize>(data.size()));
                if(bytes) {
                    env->SetByteArrayRegion(bytes, 0, static_cast<jsize>(data.size()), reinterpret_cast<const jbyte *>(data.data()));
                    if(!env->ExceptionCheck()) env->CallVoidMethod(result, artwork, bytes);
                    env->DeleteLocalRef(bytes);
                }
            }
        }
        env->DeleteLocalRef(klass);
        return env->ExceptionCheck() ? JNI_FALSE : JNI_TRUE;
    } catch(const std::exception &) {
        // A rejected/corrupt/unsupported file is handled by the platform reader.
        return JNI_FALSE;
    }
}
