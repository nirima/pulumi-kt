package com.nirima.pulumi.codegen

import com.nirima.pulumi.codegen.openapi.PulumiSchemaDownloadClient

internal enum class RealTestSchema(publisher: String, packageName: String, version: String) {
    COMMAND("pulumi", "command", "1.2.1"),
    PROXMOXVE("daniel_muehlbachler_pietrzykowski", "proxmoxve", "8.4.1"),
    CLOUDFLARE("pulumi", "cloudflare", "6.25.0");

    val schema by lazy {
        PulumiSchemaDownloadClient().downloadPackageSchema("pulumi", publisher, packageName, version)
    }
}
