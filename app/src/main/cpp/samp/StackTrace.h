//
// Created by x1y2z on 20.03.2023.
//

#ifndef LIVERUSSIA_CSTACKTRACE_H
#define LIVERUSSIA_CSTACKTRACE_H

#include <dlfcn.h>
#include <errno.h>
#include <fcntl.h>
#include <signal.h>
#include <stddef.h>
#include <stdint.h>
#include <stdio.h>
#include <string.h>
#include <time.h>
#include <ucontext.h>
#include <unistd.h>
#include <unwind.h>
#include "main.h"

extern uintptr_t g_libSAMP;
extern int g_iLastRenderedObject;

#if VER_x32
#define PRINT_CRASH_STATES(context) \
	FLog("register states:"); \
	FLog("r0: 0x%X, r1: 0x%X, r2: 0x%X, r3: 0x%X", (context)->uc_mcontext.arm_r0, (context)->uc_mcontext.arm_r1, (context)->uc_mcontext.arm_r2, (context)->uc_mcontext.arm_r3); \
	FLog("r4: 0x%x, r5: 0x%x, r6: 0x%x, r7: 0x%x", (context)->uc_mcontext.arm_r4, (context)->uc_mcontext.arm_r5, (context)->uc_mcontext.arm_r6, (context)->uc_mcontext.arm_r7); \
	FLog("r8: 0x%x, r9: 0x%x, sl: 0x%x, fp: 0x%x", (context)->uc_mcontext.arm_r8, (context)->uc_mcontext.arm_r9, (context)->uc_mcontext.arm_r10, (context)->uc_mcontext.arm_fp); \
	FLog("ip: 0x%x, sp: 0x%x, lr: 0x%x, pc: 0x%x", (context)->uc_mcontext.arm_ip, (context)->uc_mcontext.arm_sp, (context)->uc_mcontext.arm_lr, (context)->uc_mcontext.arm_pc); \
    FLog("1: libGTASA.so + 0x%X", context->uc_mcontext.arm_pc - g_libGTASA); \
    FLog("2: libGTASA.so + 0x%X", context->uc_mcontext.arm_lr - g_libGTASA); \
    FLog("1: libsamp.so + 0x%X", context->uc_mcontext.arm_pc - g_libSAMP); \
    FLog("2: libsamp.so + 0x%X", context->uc_mcontext.arm_lr - g_libSAMP);
#else
#define PRINT_CRASH_STATES(context) \
    FLog("1: libGTASA.so + 0x%lx", static_cast<unsigned long>((context)->uc_mcontext.pc - g_libGTASA)); \
    FLog("2: libGTASA.so + 0x%lx", static_cast<unsigned long>((context)->uc_mcontext.regs[30] - g_libGTASA)); \
    FLog("1: libsamp.so + 0x%lx", static_cast<unsigned long>((context)->uc_mcontext.pc - g_libSAMP)); \
    FLog("2: libsamp.so + 0x%lx", static_cast<unsigned long>((context)->uc_mcontext.regs[30] - g_libSAMP));
#endif

class CStackTrace
{
public:
    static void printBacktrace()
    {
        FLog("Last rendered object: %d", g_iLastRenderedObject);
        FLog("------------ START BACKTRACE ------------");
        PrintStackTrace();
    }

    static void writeCrashReport(int signum, const siginfo_t* info, const void* contextPtr)
    {
        char nativePath[384];
        char logPath[384];
        buildPath(nativePath, sizeof(nativePath), "SAMP/native_crash.txt");
        buildPath(logPath, sizeof(logPath), "samp_log.txt");

        CrashWriter w;
        w.fd1 = open(nativePath, O_WRONLY | O_CREAT | O_APPEND, 0666);
        w.fd2 = open(logPath, O_WRONLY | O_CREAT | O_APPEND, 0666);
        if (w.fd1 < 0 && w.fd2 < 0)
        {
            return;
        }

        struct timespec ts{};
        clock_gettime(CLOCK_REALTIME, &ts);

        w.str("\n=== NATIVE CRASH ===\n");
        w.str("time=");
        w.dec(static_cast<int64_t>(ts.tv_sec));
        w.str(" sig=");
        w.dec(signum);
        w.str(" (");
        w.str(signalName(signum));
        w.str(") code=");
        w.dec(info ? info->si_code : 0);
        w.str(" fault=0x");
        w.hex(info ? reinterpret_cast<uintptr_t>(info->si_addr) : 0, 1);
        w.str(" last_obj=");
        w.dec(g_iLastRenderedObject);
        w.ch('\n');

        w.str("libGTASA=0x");
        w.hex(g_libGTASA, 1);
        w.str(" libsamp=0x");
        w.hex(g_libSAMP, 1);
        w.ch('\n');

        const ucontext_t* ctx = reinterpret_cast<const ucontext_t*>(contextPtr);
        uintptr_t pc = 0;
        uintptr_t lr = 0;
        if (ctx)
        {
#if VER_x32
            pc = static_cast<uintptr_t>(ctx->uc_mcontext.arm_pc);
            lr = static_cast<uintptr_t>(ctx->uc_mcontext.arm_lr);
            uintptr_t sp = static_cast<uintptr_t>(ctx->uc_mcontext.arm_sp);
            writeRawAddrLine(w, "pc", pc);
            writeRawAddrLine(w, "lr", lr);
            w.str("sp=0x");
            w.hex(sp, 1);
            w.ch('\n');
#else
            pc = static_cast<uintptr_t>(ctx->uc_mcontext.pc);
            lr = static_cast<uintptr_t>(ctx->uc_mcontext.regs[30]);
            uintptr_t sp = static_cast<uintptr_t>(ctx->uc_mcontext.sp);
            uintptr_t fp = static_cast<uintptr_t>(ctx->uc_mcontext.regs[29]);
            writeRawAddrLine(w, "pc", pc);
            writeRawAddrLine(w, "lr", lr);
            w.str("sp=0x");
            w.hex(sp, 1);
            w.str(" fp=0x");
            w.hex(fp, 1);
            w.str(" x0=0x");
            w.hex(static_cast<uintptr_t>(ctx->uc_mcontext.regs[0]), 1);
            w.str(" x1=0x");
            w.hex(static_cast<uintptr_t>(ctx->uc_mcontext.regs[1]), 1);
            w.ch('\n');
#endif
        }

        // Flush header, registers and raw module offsets BEFORE dladdr / _Unwind_Backtrace
        // so the crash record survives even if symbol resolution faults or deadlocks.
        w.flush();
        if (w.fd1 >= 0) fsync(w.fd1);
        if (w.fd2 >= 0) fsync(w.fd2);

        if (ctx)
        {
            w.str("--- SYMBOLIC ---\n");
            writeAddrLine(w, "pc", pc);
            writeAddrLine(w, "lr", lr);
            w.flush();
        }

        w.str("--- BACKTRACE ---\n");
        UnwindState state{ &w, 0 };
        _Unwind_Backtrace(SafeTraceFunction, &state);
        w.str("=== END CRASH ===\n");
        w.flush();

        if (w.fd1 >= 0)
        {
            fsync(w.fd1);
            close(w.fd1);
        }
        if (w.fd2 >= 0)
        {
            fsync(w.fd2);
            close(w.fd2);
        }
    }

private:
    struct CrashWriter
    {
        int fd1 = -1;
        int fd2 = -1;
        char buf[512];
        size_t len = 0;

        static void writeAll(int fd, const char* data, size_t count)
        {
            if (fd < 0 || count == 0) return;
            size_t off = 0;
            while (off < count)
            {
                ssize_t n = write(fd, data + off, count - off);
                if (n > 0)
                {
                    off += static_cast<size_t>(n);
                }
                else if (n < 0 && errno == EINTR)
                {
                    continue;
                }
                else
                {
                    break;
                }
            }
        }

        void flush()
        {
            if (len == 0) return;
            writeAll(fd1, buf, len);
            writeAll(fd2, buf, len);
            len = 0;
        }

        void ch(char c)
        {
            if (len >= sizeof(buf)) flush();
            buf[len++] = c;
        }

        void str(const char* s, size_t maxLen = 256)
        {
            if (!s) return;
            for (size_t i = 0; i < maxLen && s[i] != '\0'; ++i)
            {
                ch(s[i]);
            }
        }

        void hex(uint64_t val, int minDigits)
        {
            static const char kHex[] = "0123456789abcdef";
            char tmp[16];
            int pos = 0;
            do
            {
                tmp[pos++] = kHex[val & 0xFULL];
                val >>= 4;
            } while (val != 0);
            while (pos < minDigits && pos < 16)
            {
                tmp[pos++] = '0';
            }
            for (int i = pos - 1; i >= 0; --i)
            {
                ch(tmp[i]);
            }
        }

        void dec(int64_t val)
        {
            if (val < 0)
            {
                ch('-');
                uint64_t u = static_cast<uint64_t>(-(val + 1)) + 1;
                udec(u);
                return;
            }
            udec(static_cast<uint64_t>(val));
        }

        void udec(uint64_t val)
        {
            char tmp[20];
            int pos = 0;
            do
            {
                tmp[pos++] = static_cast<char>('0' + (val % 10));
                val /= 10;
            } while (val != 0);
            for (int i = pos - 1; i >= 0; --i)
            {
                ch(tmp[i]);
            }
        }
    };

    struct UnwindState
    {
        CrashWriter* writer;
        int count;
    };

    static const char* signalName(int signum)
    {
        switch (signum)
        {
            case SIGSEGV: return "SIGSEGV";
            case SIGABRT: return "SIGABRT";
            case SIGFPE:  return "SIGFPE";
            case SIGBUS:  return "SIGBUS";
            default:      return "SIG";
        }
    }

    static size_t boundedLen(const char* s, size_t maxLen)
    {
        if (!s) return 0;
        size_t n = 0;
        while (n < maxLen && s[n] != '\0') ++n;
        return n;
    }

    static void buildPath(char* out, size_t outSize, const char* rel)
    {
        const char* fallback = "/storage/emulated/0/Android/data/com.samp.mobile/files/";
        const char* base = fallback;
        size_t baseLen = 0;

        if (g_pszStorage && g_pszStorage[0] == '/')
        {
            size_t candidateLen = boundedLen(g_pszStorage, 256);
            if (candidateLen > 0 && candidateLen < 256)
            {
                base = g_pszStorage;
                baseLen = candidateLen;
            }
        }
        if (baseLen == 0)
        {
            baseLen = boundedLen(fallback, 256);
        }

        size_t pos = 0;
        for (size_t i = 0; i < baseLen && pos + 1 < outSize; ++i)
        {
            out[pos++] = base[i];
        }
        if (pos > 0 && out[pos - 1] != '/' && pos + 1 < outSize)
        {
            out[pos++] = '/';
        }
        size_t relLen = boundedLen(rel, 120);
        for (size_t i = 0; i < relLen && pos + 1 < outSize; ++i)
        {
            out[pos++] = rel[i];
        }
        out[pos] = '\0';
    }

    static void writeRawAddrLine(CrashWriter& w, const char* label, uintptr_t addr)
    {
        w.str(label);
        w.str("=0x");
        w.hex(addr, 1);
        if (g_libSAMP && addr >= g_libSAMP)
        {
            w.str(" samp+0x");
            w.hex(addr - g_libSAMP, 1);
        }
        if (g_libGTASA && addr >= g_libGTASA)
        {
            w.str(" gta+0x");
            w.hex(addr - g_libGTASA, 1);
        }
        w.ch('\n');
    }

    static void writeAddrLine(CrashWriter& w, const char* label, uintptr_t addr)
    {
        w.str(label);
        w.str("=0x");
        w.hex(addr, 1);

        Dl_info info{};
        if (addr != 0 && dladdr(reinterpret_cast<void*>(addr), &info) != 0 && info.dli_fbase != nullptr)
        {
            uintptr_t base = reinterpret_cast<uintptr_t>(info.dli_fbase);
            w.str(" rel=0x");
            w.hex(addr - base, 1);
            w.str(" lib=");
            w.str(info.dli_fname ? info.dli_fname : "?");
            if (info.dli_sname)
            {
                w.str(" sym=");
                w.str(info.dli_sname);
                if (info.dli_saddr)
                {
                    uintptr_t saddr = reinterpret_cast<uintptr_t>(info.dli_saddr);
                    if (addr >= saddr)
                    {
                        w.str("+0x");
                        w.hex(addr - saddr, 1);
                    }
                }
            }
        }
        else
        {
            if (g_libSAMP && addr >= g_libSAMP)
            {
                w.str(" samp+0x");
                w.hex(addr - g_libSAMP, 1);
            }
            if (g_libGTASA && addr >= g_libGTASA)
            {
                w.str(" gta+0x");
                w.hex(addr - g_libGTASA, 1);
            }
        }
        w.ch('\n');
    }

    static _Unwind_Reason_Code SafeTraceFunction(_Unwind_Context* context, void* arg)
    {
        UnwindState* state = static_cast<UnwindState*>(arg);
        if (!state || !state->writer || state->count >= 64)
        {
            return _URC_END_OF_STACK;
        }

        uintptr_t pc = _Unwind_GetIP(context);
        if (pc == 0)
        {
            return _URC_END_OF_STACK;
        }

        CrashWriter& w = *state->writer;
        w.ch('#');
        if (state->count < 10) w.ch('0');
        w.dec(state->count);
        w.ch(' ');
        writeAddrLine(w, "pc", pc);
        ++state->count;
        return _URC_NO_REASON;
    }

    static _Unwind_Reason_Code TraceFunction(_Unwind_Context* context, void* arg) {
        uintptr_t pc = _Unwind_GetIP(context);

        Dl_info info{};
        if (dladdr(reinterpret_cast<void*>(pc), &info) && info.dli_fbase != nullptr) {
            FLog("[adr: %p rel: 0x%lx lib: %s] %s",
                 reinterpret_cast<void*>(pc),
                 static_cast<unsigned long>(pc - reinterpret_cast<uintptr_t>(info.dli_fbase)),
                 info.dli_fname ? info.dli_fname : "?",
                 info.dli_sname ? info.dli_sname : "name not found");
        } else {
            FLog("[adr: %p samp: 0x%lx gta: 0x%lx] name not found",
                 reinterpret_cast<void*>(pc),
                 static_cast<unsigned long>(pc - g_libSAMP),
                 static_cast<unsigned long>(pc - g_libGTASA));
        }

        return _URC_NO_REASON;
    }

    static void PrintStackTrace() {
        _Unwind_Backtrace(TraceFunction, nullptr);
    }
};

#endif //LIVERUSSIA_CSTACKTRACE_H
