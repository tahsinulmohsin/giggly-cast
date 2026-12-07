/*
 * Giggly Cast: Android backend for UxPlay's dnssd interface.
 *
 * UxPlay's protocol engine keeps a dnssd_t that describes the receiver (name, hardware
 * address, feature bits, pairing key) and echoes the Bonjour TXT records back to clients in
 * its GET /info replies. Upstream ships two backends that *also* announce on the network
 * (Bonjour/Avahi via dns_sd.h, or a bundled mdnsd). On Android the system's NsdManager does
 * the announcing, so this backend only builds the TXT records. They are byte-for-byte the
 * same as lib/mdnsd/dnssd_mdnsd.c builds them, and the Kotlin side reads them back
 * (gc_engine_*_txt) to publish exactly what the engine will later claim.
 *
 * Copyright (C) 2026 Giggly Cast contributors. GPL-3.0-or-later, like the UxPlay code it extends.
 */

#include <assert.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

#include "dnssd.h"
#include "dnssdint.h"
#include "utils.h"

#define TXT_MAX 1024

typedef struct {
    unsigned char bytes[TXT_MAX];
    int length;
} txt_t;

typedef struct dnssd_private_s {
    txt_t raop;
    txt_t airplay;
    unsigned short raop_port;
    unsigned short airplay_port;
} dnssd_private_t;

/* Appends one "key=value" character-string (length-prefixed, max 255 bytes). 0 on success. */
static int txt_add(txt_t *txt, const char *key, const char *value) {
    size_t klen = strlen(key);
    size_t vlen = value ? strlen(value) : 0;
    size_t len = klen + 1 + vlen;
    if (len > 255 || txt->length + 1 + (int) len > TXT_MAX) return -1;
    txt->bytes[txt->length++] = (unsigned char) len;
    memcpy(txt->bytes + txt->length, key, klen);
    txt->length += (int) klen;
    txt->bytes[txt->length++] = '=';
    if (vlen) memcpy(txt->bytes + txt->length, value, vlen);
    txt->length += (int) vlen;
    return 0;
}

static int build_raop_txt(dnssd_t *pub) {
    dnssd_private_t *p = (dnssd_private_t *) pub->dnssd_private;
    char features[22] = {0};
    const char *pw = "false";
    const char *sf = RAOP_SF;

    switch (pub->pin_pw) {
    case 1:  pw = "true"; sf = "0x8c"; break;
    case 2:
    case 3:  pw = "true"; sf = "0x84"; break;
    default: break;
    }
    if (!pub->pk) return -1;

    snprintf(features, sizeof(features), "0x%X,0x%X", pub->features1, pub->features2);
    p->raop.length = 0;
    return txt_add(&p->raop, "ch", RAOP_CH) ||
           txt_add(&p->raop, "cn", RAOP_CN) ||
           txt_add(&p->raop, "da", RAOP_DA) ||
           txt_add(&p->raop, "et", RAOP_ET) ||
           txt_add(&p->raop, "vv", RAOP_VV) ||
           txt_add(&p->raop, "ft", features) ||
           txt_add(&p->raop, "am", GLOBAL_MODEL) ||
           txt_add(&p->raop, "md", RAOP_MD) ||
           txt_add(&p->raop, "rhd", RAOP_RHD) ||
           txt_add(&p->raop, "pw", pw) ||
           txt_add(&p->raop, "sr", RAOP_SR) ||
           txt_add(&p->raop, "ss", RAOP_SS) ||
           txt_add(&p->raop, "sv", RAOP_SV) ||
           txt_add(&p->raop, "tp", RAOP_TP) ||
           txt_add(&p->raop, "txtvers", RAOP_TXTVERS) ||
           txt_add(&p->raop, "sf", sf) ||
           txt_add(&p->raop, "vs", RAOP_VS) ||
           txt_add(&p->raop, "vn", RAOP_VN) ||
           txt_add(&p->raop, "pk", pub->pk);
}

static int build_airplay_txt(dnssd_t *pub) {
    dnssd_private_t *p = (dnssd_private_t *) pub->dnssd_private;
    char device_id[3 * MAX_HWADDR_LEN];
    char features[22] = {0};

    if (!pub->pk) return -1;
    if (utils_hwaddr_airplay(device_id, sizeof(device_id), pub->hw_addr, pub->hw_addr_len) < 0) return -1;

    snprintf(features, sizeof(features), "0x%X,0x%X", pub->features1, pub->features2);
    p->airplay.length = 0;
    return txt_add(&p->airplay, "deviceid", device_id) ||
           txt_add(&p->airplay, "features", features) ||
           txt_add(&p->airplay, "pw", pub->pin_pw ? "true" : "false") ||
           txt_add(&p->airplay, "flags", "0x4") ||
           txt_add(&p->airplay, "model", GLOBAL_MODEL) ||
           txt_add(&p->airplay, "pk", pub->pk) ||
           txt_add(&p->airplay, "pi", AIRPLAY_PI) ||
           txt_add(&p->airplay, "srcvers", AIRPLAY_SRCVERS) ||
           txt_add(&p->airplay, "vv", AIRPLAY_VV);
}

void *dnssd_private_init(dnssd_t *pub, int *error) {
    if (error) *error = DNSSD_ERROR_NOERROR;
    if (pub->hw_addr_len != MAX_HWADDR_LEN) {
        if (error) *error = DNSSD_ERROR_HWADDRLEN;
        return NULL;
    }
    dnssd_private_t *p = (dnssd_private_t *) calloc(1, sizeof(dnssd_private_t));
    if (!p && error) *error = DNSSD_ERROR_OUTOFMEM;
    return p;
}

void dnssd_private_destroy(void *priv) { free(priv); }

/* Nothing is announced from native code, so there is nothing to withdraw here. */
void dnssd_private_unregister(void *priv) { (void) priv; }

/* "Registering" builds the TXT record; NsdManager publishes it (see MdnsAdvertiser.kt). */
int dnssd_register_raop(dnssd_t *pub, unsigned short port) {
    assert(pub && pub->dnssd_private);
    ((dnssd_private_t *) pub->dnssd_private)->raop_port = port;
    return build_raop_txt(pub);
}

int dnssd_register_airplay(dnssd_t *pub, unsigned short port) {
    assert(pub && pub->dnssd_private);
    ((dnssd_private_t *) pub->dnssd_private)->airplay_port = port;
    return build_airplay_txt(pub);
}

void dnssd_unregister_raop(dnssd_t *pub) { (void) pub; }
void dnssd_unregister_airplay(dnssd_t *pub) { (void) pub; }

const char *dnssd_get_raop_txt(dnssd_t *pub, int *length) {
    dnssd_private_t *p = (dnssd_private_t *) pub->dnssd_private;
    *length = p->raop.length;
    return (const char *) p->raop.bytes;
}

const char *dnssd_get_airplay_txt(dnssd_t *pub, int *length) {
    dnssd_private_t *p = (dnssd_private_t *) pub->dnssd_private;
    *length = p->airplay.length;
    return (const char *) p->airplay.bytes;
}

int dnssd_get_service_fd(dnssd_t *pub, int service) { (void) pub; (void) service; return -1; }
int dnssd_process_service(dnssd_t *pub, int service) { (void) pub; (void) service; return 0; }

void dnssd_error_text(int *error, const char *appname) {
    (void) appname;
    fprintf(stderr, "dnssd (android backend) error %d\n", error ? *error : -1);
}
