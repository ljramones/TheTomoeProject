// Built only for a new personal reader binding. Paths and expected digests are compiled in.
#import <CommonCrypto/CommonDigest.h>
#import <Foundation/Foundation.h>
#import <Security/Security.h>
#include <readpassphrase.h>
#include <unistd.h>
#include "ReaderPins.h"

static void erase(char *buffer, size_t n) {
    volatile char *p = buffer;
    while (n--) *p++ = 0;
}
static void require(BOOL ok) {
    if (!ok) {
        fputs("Dedicated reader binding or credential unavailable.\n", stderr);
        exit(2);
    }
}
static NSString *hashFile(NSString *path) {
    NSData *bytes = [NSData dataWithContentsOfFile:path options:NSDataReadingMappedIfSafe error:nil];
    require(bytes != nil && bytes.length <= UINT32_MAX);
    unsigned char digest[CC_SHA256_DIGEST_LENGTH];
    CC_SHA256(bytes.bytes, (CC_LONG)bytes.length, digest);
    NSMutableString *hex = [NSMutableString string];
    for (int i = 0; i < CC_SHA256_DIGEST_LENGTH; i++) [hex appendFormat:@"%02x", digest[i]];
    return hex;
}
int main(int argc, char **argv) {
    @autoreleasepool {
        require(argc == 2);
        NSString *op = [NSString stringWithUTF8String:argv[1]];
#ifdef READER_SYNTHETIC_ONLY
        require([op isEqual:@"synthetic"]);
#endif
        BOOL setup = [op isEqual:@"setup"];
        require(setup || [op isEqual:@"real"] || [op isEqual:@"synthetic"]);
        NSDictionary *pins = READER_PINS;
        for (NSString *path in pins) require([[hashFile(path) lowercaseString] isEqual:pins[path]]);
        SecKeychainRef kc = NULL;
        require(SecKeychainOpen(READER_LOGIN, &kc) == errSecSuccess);
        NSMutableDictionary *q = [@{
            (__bridge id)kSecClass : (__bridge id)kSecClassGenericPassword,
            (__bridge id)kSecAttrService : @"org.tomoe.personal.book-two-reader.v1",
            (__bridge id)kSecAttrAccount : @READER_ACCOUNT
        } mutableCopy];
        if (setup) {
            SecTrustedApplicationRef app = NULL;
            SecAccessRef acl = NULL;
            require(SecTrustedApplicationCreateFromPath(NULL, &app) == errSecSuccess);
            require(SecAccessCreate(CFSTR("Dedicated personal two-chapter reader"),
                                    (__bridge CFArrayRef) @[ (__bridge id)app ], &acl) == errSecSuccess);
            q[(__bridge id)kSecUseKeychain] = (__bridge id)kc;
            q[(__bridge id)kSecAttrAccess] = (__bridge id)acl;
            char key[4096] = {0};
            require(readpassphrase("New dedicated reader runtime key (hidden): ", key, sizeof(key),
                                   RPP_REQUIRE_TTY) != NULL);
            size_t n = strlen(key);
            require(n > 0 && n < sizeof(key) - 1);
            for (size_t i = 0; i < n; i++)
                require((unsigned char)key[i] >= 33 && (unsigned char)key[i] <= 126);
            q[(__bridge id)kSecValueData] = [NSData dataWithBytes:key length:n];
            erase(key, sizeof(key));
            require(SecItemAdd((__bridge CFDictionaryRef)q, NULL) == errSecSuccess);
            return 0;
        }
        q[(__bridge id)kSecMatchSearchList] = @[ (__bridge id)kc ];
        q[(__bridge id)kSecReturnData] = @YES;
        CFTypeRef raw = NULL;
        require(SecItemCopyMatching((__bridge CFDictionaryRef)q, &raw) == errSecSuccess);
        NSData *key = CFBridgingRelease(raw);
        require(key.length > 0 && key.length < 4095);
        char credential[4200] = "CONTROL_PLANE_API_KEY=";
        memcpy(credential + strlen(credential), key.bytes, key.length);
        const char *env[] = {"PATH=/usr/bin:/bin", "HOME=" READER_SCRATCH, "TMPDIR=" READER_SCRATCH,
                             credential, NULL};
        NSString *profile = [@"reader-" stringByAppendingString:op];
        const char *args[] = {READER_CLIENT,
                              "run",
                              "--profile",
                              profile.UTF8String,
                              "--profile-dir",
                              READER_PROFILES,
                              "--health.listen-addr",
                              "127.0.0.1:0",
                              "--admin-ui.enabled=false",
                              "--open-web-ui=false",
                              "--mcp.stdio-send-initialized-notification",
                              "--pid.file",
                              READER_PID,
                              "--health.url-file",
                              READER_HEALTH,
                              NULL};
        execve(READER_CLIENT, (char *const *)args, (char *const *)env);
        erase(credential, sizeof(credential));
        return 2;
    }
}
