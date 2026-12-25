# Modpacks

Every list route on this page answers one window of rows at a time, newest first. `size` holds 1 to 100 rows, 100 when absent, and `after` is the cursor a previous answer's `rel="next"` link named; any other value, either given twice, or a `page` is answered `400`. The rows come as before, as a JSON array, and the response names the whole collection's size in `X-Total-Count` and, in a `Link` header, the first window and, while rows remain, the next. The links are query-only, such as `<?after=…&size=100>`, and resolve against the URL you asked. To read a whole collection, follow `rel="next"` until there is none; a row added or deleted meanwhile moves no other row.

<api-endpoint openapi-path="./../api-docs.yaml" endpoint="/api/v2/modpacks/upload" method="POST">
    <request>
        <sample lang="bash">
        curl --location 'http://localhost:8080/api/v2/modpacks/upload' \
        --form 'file=@"/G:/Minecraft/SCP/Releases/SCP 4/Clients/Survive Create Prosper 4 1.16.5-4.7.0.zip"' \
        --form 'minecraftVersion="1.16.5"' \
        --form 'modloader="Forge"' \
        --form 'modloaderVersion="36.2.39"' \
        --form 'startArgs="-Xmx4G -Xms4G"' \
        --form 'clientMods="moda-, modb, modc"' \
        --form 'whiteListMods="modx-, mody, modz"'
        </sample>
    </request>
    <response type="202">
        <sample>
        {
            "uploadId": "0b5c3a1e-7d2f-4c4e-9a51-2f1d0c3b8e77",
            "state": "SCANNING",
            "answer": null
        }
        </sample>
    </response>
    <response type="400">
        <sample>
        {
            "message": "Invalid ZIP-file, Minecraft version, Modloader or Modloader version configuration.",
            "success": false,
            "modPackId": null,
            "runConfigId": null,
            "serverPackId": null,
            "status": "ERROR"
        }
        </sample>
    </response>
    <response type="403">
        <sample>
        {
            "message": "Requests from this address are refused until 2026-12-07T08:01:00.589Z, after an upload from it was discarded on security grounds.",
            "success": false,
            "modPackId": null,
            "runConfigId": null,
            "serverPackId": null,
            "status": "ERROR",
            "rejection": "BANNED",
            "retryAfterSeconds": 86340,
            "bannedUntil": "2026-12-07T08:01:00.589Z"
        }
        </sample>
        <sample>
        {
            "message": "Requests from this address are not accepted.",
            "success": false,
            "modPackId": null,
            "runConfigId": null,
            "serverPackId": null,
            "status": "ERROR",
            "rejection": "BLACKLISTED"
        }
        </sample>
    </response>
    <response type="429">
        <sample>
        {
            "message": "Upload limit reached: one address may upload 5 modpacks per hour. Try again in 12 minutes.",
            "success": false,
            "modPackId": null,
            "runConfigId": null,
            "serverPackId": null,
            "status": "ERROR",
            "rejection": "HOURLY_LIMIT",
            "retryAfterSeconds": 720
        }
        </sample>
    </response>
    <response type="503">
        <sample>
        {
            "message": "ServerPackCreator is resetting. Uploads and generation requests are paused; try again in a few minutes.",
            "success": false,
            "modPackId": null,
            "runConfigId": null,
            "serverPackId": null,
            "status": "ERROR"
        }
        </sample>
        <sample>
        {
            "message": "The virus scanner is not available right now, so the upload was not accepted. Try again in a few minutes.",
            "success": false,
            "modPackId": null,
            "runConfigId": null,
            "serverPackId": null,
            "status": "ERROR",
            "rejection": "SCANNER_UNAVAILABLE",
            "retryAfterSeconds": 60
        }
        </sample>
    </response>
</api-endpoint>

<api-endpoint openapi-path="./../api-docs.yaml" endpoint="/api/v2/modpacks/upload/{uploadId}" method="GET">
    <request>
        <sample lang="bash">
        curl --location 'http://localhost:8080/api/v2/modpacks/upload/0b5c3a1e-7d2f-4c4e-9a51-2f1d0c3b8e77'
        </sample>
    </request>
    <response type="200">
        <sample>
        {
            "uploadId": "0b5c3a1e-7d2f-4c4e-9a51-2f1d0c3b8e77",
            "state": "SCANNING",
            "answer": null
        }
        </sample>
        <sample>
        {
            "uploadId": "0b5c3a1e-7d2f-4c4e-9a51-2f1d0c3b8e77",
            "state": "STORED",
            "answer": {
                "message": "File is being stored and will be queued for checks.",
                "success": true,
                "modPackId": "6750c9c1e4b0a92d3c8f1a2b",
                "runConfigId": "6750c9c1e4b0a92d3c8f1a2c",
                "serverPackId": null,
                "status": "QUEUED"
            }
        }
        </sample>
        <sample>
        {
            "uploadId": "0b5c3a1e-7d2f-4c4e-9a51-2f1d0c3b8e77",
            "state": "REFUSED",
            "answer": {
                "message": "Modpack already exists. Not storing. Match found with hash 54c60e2cc5655eb81e007b12fde1030ed1efd74caa2f965008beff298b787931 in Survive Create Prosper 4.zip (6750c9c1e4b0a92d3c8f1a2b)",
                "success": false,
                "modPackId": "6750c9c1e4b0a92d3c8f1a2b",
                "runConfigId": "6750c9c1e4b0a92d3c8f1a2c",
                "serverPackId": null,
                "status": "ERROR"
            }
        }
        </sample>
        <sample>
        {
            "uploadId": "0b5c3a1e-7d2f-4c4e-9a51-2f1d0c3b8e77",
            "state": "REFUSED",
            "answer": {
                "message": "The upload was discarded on security grounds. Requests from this address are refused until 2026-12-07T08:01:00.589Z.",
                "success": false,
                "modPackId": null,
                "runConfigId": null,
                "serverPackId": null,
                "status": "ERROR",
                "rejection": "THREAT",
                "bannedUntil": "2026-12-07T08:01:00.589Z"
            }
        }
        </sample>
        <sample>
        {
            "uploadId": "0b5c3a1e-7d2f-4c4e-9a51-2f1d0c3b8e77",
            "state": "REFUSED",
            "answer": {
                "message": "The virus scanner could not check this archive in full, because it is too large, too deeply nested or encrypted, so it was not accepted.",
                "success": false,
                "modPackId": null,
                "runConfigId": null,
                "serverPackId": null,
                "status": "ERROR",
                "rejection": "NOT_SCANNABLE"
            }
        }
        </sample>
    </response>
    <response type="404">
        <sample>
        An upload this instance never took, or forgot an hour after it ended or when it restarted.
        </sample>
    </response>
</api-endpoint>

<api-endpoint openapi-path="./../api-docs.yaml" endpoint="/api/v2/modpacks/upload/allowance" method="GET">
    <request>
        <sample lang="bash">
        curl --location 'http://localhost:8080/api/v2/modpacks/upload/allowance'
        </sample>
    </request>
    <response type="200">
        <sample>
        {
            "enabled": true,
            "limit": 5,
            "remaining": 0,
            "resetsAt": "2026-12-06T12:55:00Z",
            "retryAfterSeconds": 720,
            "banned": false,
            "bannedUntil": null,
            "blacklisted": false
        }
        </sample>
    </response>
</api-endpoint>

<api-endpoint openapi-path="./../api-docs.yaml" endpoint="/api/v2/modpacks/generate" method="POST">
    <request>
        <sample lang="bash">
            curl --location 'http://localhost:8080/api/v2/modpacks/generate' \
            --form 'modPackID="1"' \
            --form 'minecraftVersion="1.12.2"' \
            --form 'modloader="Forge"' \
            --form 'modloaderVersion="14.23.5.2860"' \
            --form 'startArgs="-Xmx4G -Xms4G"' \
            --form 'clientMods="something-, and-more-"' \
            --form 'whiteListMods="modx-, mody, modz"'
        </sample>
    </request>
    <response type="200">
        <sample>
            {
                "message": "Generation of ServerPack, from existing ModPack, with different config, queued.",
                "success": true,
                "modPackId": 1,
                "runConfigId": 53,
                "serverPackId": null,
                "status": "QUEUED"
            }
        </sample>
    </response>
    <response type="400">
        <sample>
        {
            "message": "Modpack not found.",
            "success": false,
            "modPackId": 1,
            "runConfigId": null,
            "serverPackId": null,
            "status": "ERROR"
        }
        </sample>
        <sample>
        {
            "message": "Server Pack already exists for the requested ModPack and RunConfiguration.",
            "success": false,
            "modPackId": 1,
            "runConfigId": 2,
            "serverPackId": 3,
            "status": "GENERATED"
        }
        </sample>
    </response>
    <response type="409">
        <sample>
        {
            "message": "This modpack is already queued or being generated with this configuration. Wait for it to finish.",
            "success": false,
            "modPackId": 1,
            "runConfigId": 2,
            "serverPackId": null,
            "status": "QUEUED"
        }
        </sample>
    </response>
    <response type="429">
        <sample>
        {
            "message": "Generation limit reached: one address may request 10 server pack generations per hour. Try again in 12 minutes.",
            "success": false,
            "modPackId": null,
            "runConfigId": null,
            "serverPackId": null,
            "status": "ERROR",
            "rejection": "HOURLY_LIMIT",
            "retryAfterSeconds": 720
        }
        </sample>
    </response>
    <response type="503">
        <sample>
        {
            "message": "The generation queue is full. Try again in a minute, once a server pack ahead of yours has been generated.",
            "success": false,
            "modPackId": null,
            "runConfigId": null,
            "serverPackId": null,
            "status": "ERROR",
            "rejection": "QUEUE_FULL",
            "retryAfterSeconds": 60
        }
        </sample>
    </response>
</api-endpoint>

<api-endpoint openapi-path="./../api-docs.yaml" endpoint="/api/v2/modpacks/{id}" method="GET">
    <request>
        <sample lang="bash">
            curl --location 'http://localhost:8080/api/v2/modpacks/1'
        </sample>
    </request>
    <response type="200">
        <sample>
        {
            "source": "ZIP",
            "name": "Survive Create Prosper 4.zip",
            "id": 1,
            "size": 512753664,
            "status": "GENERATED",
            "serverPacks": [
                {
                    "id": 1,
                    "size": 370147328,
                    "downloads": 2,
                    "confirmedWorking": 0,
                    "dateCreated": 1707166386123,
                    "fileID": 1707166382296,
                    "sha256": "7b1883b25771c9c5699cee05036e37dc6418613634283fc1f012ff5109cba42b",
                    "runConfiguration": {
                        "id": 1,
                        "minecraftVersion": "1.16.5",
                        "modloader": "Forge",
                        "modloaderVersion": "36.2.39",
                        "startArgs": [
                            "-Xms4G",
                            ...,
                            "-Daikars.new.flags=true"
                        ],
                        "clientMods": [
                            "3dskinlayers-",
                            ...,
                            "yisthereautojump-"
                        ],
                        "whitelistedMods": [
                            "Ping-Wheel-"
                        ]
                    }
                }
            ],
            "sha256": "54c60e2cc5655eb81e007b12fde1030ed1efd74caa2f965008beff298b787931",
            "versionID": "",
            "dateCreated": 1707165869942,
            "projectID": ""
        }
        </sample>
    </response>
</api-endpoint>

<api-endpoint openapi-path="./../api-docs.yaml" endpoint="/api/v2/modpacks/download/{id}" method="GET">
    <request>
        <sample lang="bash">
            curl --location 'http://localhost:8080/api/v2/modpacks/download/1'
        </sample>
    </request>
</api-endpoint>

<api-endpoint openapi-path="./../api-docs.yaml" endpoint="/api/v2/modpacks/all" method="GET">
    <response type="200">
        <sample>
            [
                {
                    "source": "ZIP",
                    "name": "TNP Limitless 6 - LL6 - Custom.zip",
                    "id": 2,
                    "size": 976224256,
                    "status": "GENERATING",
                    "serverPacks": [],
                    "sha256": "b32c0a93a5965a4ad9da08c2b0f66550abe62b2fc3c25c915df13d8bf0adb267",
                    "versionID": "",
                    "dateCreated": 1707588044832,
                    "projectID": ""
                },
                {
                    "source": "ZIP",
                    "name": "Survive Create Prosper 4.zip",
                    "id": 1,
                    "size": 512753664,
                    "status": "GENERATED",
                    "serverPacks": [
                        {
                            "id": 1,
                            "size": 370147328,
                            "downloads": 2,
                            "confirmedWorking": 0,
                            "dateCreated": 1707166386123,
                            "fileID": 1707166382296,
                            "sha256": "7b1883b25771c9c5699cee05036e37dc6418613634283fc1f012ff5109cba42b",
                            "runConfiguration": {
                                "id": 1,
                                "minecraftVersion": "1.16.5",
                                "modloader": "Forge",
                                "modloaderVersion": "36.2.39",
                                "startArgs": [
                                    "-Xms4G",
                                    ...,
                                    "-Daikars.new.flags=true"
                                ],
                                "clientMods": [
                                    "3dskinlayers-",
                                    ...,
                                    "yisthereautojump-"
                                ],
                                "whitelistedMods": [
                                    "Ping-Wheel-"
                                ]
                            }
                        }
                    ],
                    "sha256": "54c60e2cc5655eb81e007b12fde1030ed1efd74caa2f965008beff298b787931",
                    "versionID": "",
                    "dateCreated": 1707165869942,
                    "projectID": ""
                }
            ]
        </sample>
    </response>
</api-endpoint>

