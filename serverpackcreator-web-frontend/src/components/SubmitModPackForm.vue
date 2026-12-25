<template>
  <q-tabs v-model="tab" dense active-color="primary" indicator-color="secondary" narrow-indicator>
    <q-tab name="upload" label="Upload"/>
    <q-tab name="regeneration" label="Regeneration"/>
  </q-tabs>

  <q-separator/>

  <q-tab-panels v-model="tab">
    <q-tab-panel name="upload">
      <q-form @submit="onSubmit" ref="upload">
        <q-item>
          <q-item-section style="margin-bottom: 20px;">
            <q-btn-dropdown label="Minecraft Version">
              <q-list>
                <q-item v-for="version in minecraftVersions" v-bind:key="version" v-close-popup clickable
                        @click="selectedMinecraft(version)">
                  <q-item-section>
                    {{ version }}
                  </q-item-section>
                </q-item>
              </q-list>
            </q-btn-dropdown>
          </q-item-section>

          <q-item-section>
            <q-input
              label-color="accent"
              name="minecraftVersion"
              style="margin-right: 10px;"
              dense rounded outlined readonly
              v-model="minecraftVersion"
              label="Minecraft Version"
              hint="The Minecraft version your modpack uses."
            >
              <template v-slot:append>
                <q-icon name="pin" color="accent"/>
              </template>
            </q-input>
          </q-item-section>
        </q-item>

        <q-item>
          <q-item-section style="margin-bottom: 20px;">
            <q-btn-dropdown label="Modloader">
              <q-list>
                <q-item v-for="loader in modloaders" v-bind:key="loader" v-close-popup clickable
                        @click="modloaderSelected(loader)">
                  <q-item-section>
                    {{ loader }}
                  </q-item-section>
                </q-item>
              </q-list>
            </q-btn-dropdown>
          </q-item-section>
          <q-item-section>
            <q-input
              label-color="accent"
              name="modloader"
              style="margin-right: 10px;"
              dense rounded outlined readonly
              v-model="modloader"
              label="Modloader"
              hint="The modlaoder your modpack uses."
            >
              <template v-slot:append>
                <q-icon name="pin" color="accent"/>
              </template>
            </q-input>
          </q-item-section>
        </q-item>

        <q-item>
          <q-item-section style="margin-bottom: 20px;">
            <q-btn-dropdown label="Modloader Version">
              <q-list>
                <q-item v-for="version in modloaderVersions" v-bind:key="version" v-close-popup clickable
                        @click="setModloaderVersion(version)">
                  <q-item-section>
                    {{ version }}
                  </q-item-section>
                </q-item>
              </q-list>
            </q-btn-dropdown>
          </q-item-section>
          <q-item-section>
            <q-input
              label-color="accent"
              name="modloaderVersion"
              style="margin-right: 10px;"
              dense rounded outlined readonly
              v-model="modloaderVersion"
              label="Modloader Version"
              hint="The modloader version your modpack uses."
            >
              <template v-slot:append>
                <q-icon name="pin" color="accent"/>
              </template>
            </q-input>
          </q-item-section>
        </q-item>

        <q-separator inset spaced/>

        <q-expansion-item expand-separator label="Customizations" icon="tune">
          <q-item>
            <q-item-section>
              <q-input
                label-color="accent"
                name="startArgs"
                style="margin-right: 10px;"
                filled dense
                type="textarea"
                v-model="startArgs"
                label="Start Arguments"
                hint="JVM flags and start arguments for your server."
              />
            </q-item-section>
          </q-item>

          <q-separator inset spaced/>

          <q-item>
            <q-item-section>
              <q-input
                label-color="accent"
                name="clientMods"
                style="margin-right: 10px;"
                filled dense
                type="textarea"
                v-model="clientMods"
                label="Clientside Mods"
                hint="Clientside mods to exclude from your server pack."
              />
            </q-item-section>
          </q-item>

          <q-separator inset spaced/>

          <q-item>
            <q-item-section>
              <q-input
                label-color="accent"
                name="whiteListMods"
                style="margin-right: 10px;"
                filled dense
                type="textarea"
                v-model="whiteListMods"
                label="Whitelisted Mods"
                hint="Mods to ensure to NOT exclude from your server pack."
              />
            </q-item-section>
          </q-item>
        </q-expansion-item>

        <q-separator inset spaced/>

        <q-item>
          <q-item-section>
            <q-file label-color="accent" filled bottom-slots v-model="file" label="Modpack ZIP" counter
                    @rejected="onRejected" accept=".zip" :disable="allowance.exhausted"
                    style="margin-right: 10px;" name="file">
              <template v-slot:file="{ file }">
                <q-chip
                  class="full-width q-my-xs"
                  square
                >
                  <q-linear-progress v-if="progress > 0" :stripe="progress === 1" class="absolute-full full-height" :value="progress"
                                     color="positive" track-color="primary" instant-feedback>
                    <div class="absolute-full flex-center" style="display: flex; justify-content: flex-end; margin-right: 10px;">
                      <q-badge v-if="progress < 1" color="white" text-color="accent" :label="'Uploaded: ' + Math.round(progress * 100) + '%'"/>
                      <q-badge v-else color="white" text-color="accent" label="Upload done. Checking..."/>
                    </div>
                  </q-linear-progress>

                  <div class="ellipsis relative-position">
                    {{ file.name }}
                  </div>

                  <q-tooltip>
                    {{ file.name }}
                  </q-tooltip>
                </q-chip>
              </template>
              <template v-slot:prepend>
                <q-icon name="folder_zip" @click.stop.prevent/>
              </template>
              <template v-slot:append>
                <q-icon v-if="!uploading" name="close" @click.stop.prevent="file = null" class="cursor-pointer"/>
                <q-btn dense flat icon="help_outline" round @click="zipInfo = true"/>
              </template>

              <template v-slot:hint>
                ZIP-archive of your modpack.
              </template>
            </q-file>
          </q-item-section>
        </q-item>

        <q-item>
          <q-item-section>
            <UploadAllowanceNotice/>
          </q-item-section>
        </q-item>

        <q-item>
          <q-item-section>
            <q-btn label="Upload & Submit" type="submit" color="primary" :disable="uploading || allowance.exhausted"
                   :loading="uploading"/>
          </q-item-section>
        </q-item>

        <q-item v-if="scanning">
          <q-item-section class="text-caption">{{ $t('upload.scanning') }}</q-item-section>
        </q-item>
      </q-form>
    </q-tab-panel>

    <q-tab-panel name="regeneration">
      <q-form @submit="onSubmitRegeneration" ref="regeneration">
        <q-item>
          <q-item-section style="margin-bottom: 20px;">
            <q-btn-dropdown label="ModPack ID" @before-show="refreshModPackIDs">
              <q-list>
                <q-item v-for="id in modPackIDs" v-bind:key="id" v-close-popup clickable
                        @click="selectedModPack(id)">
                  <q-item-section>
                    {{ id }}
                    <q-tooltip anchor="bottom right" self="top middle">
                      <div class="row" v-if="(modPacks[id]?.projectID?.length ?? 0) > 0">
                        Project ID: {{ modPacks[id]?.projectID }}
                      </div>
                      <div class="row" v-if="(modPacks[id]?.versionID?.length ?? 0) > 0">
                        Version ID: {{ modPacks[id]?.versionID }}
                      </div>
                      <div class="row">
                        Date Created: {{ date.formatDate(modPacks[id]?.dateCreated ?? '', 'YYYY-MM-DD : HH:mm') }}
                      </div>
                      <div class="row">
                        Name: {{ modPacks[id]?.name }}
                      </div>
                      <div class="row">
                        Size: {{ modPacks[id]?.size }}
                      </div>
                      <div class="row">
                        Status: {{ modPacks[id]?.status }}
                      </div>
                      <div class="row">
                        Source: {{ modPacks[id]?.source }}
                      </div>
                      <div class="row">
                        SHA256 Hash: {{ modPacks[id]?.sha256 }}
                      </div>
                      <div class="row">
                        Server Packs: {{ modPacks[id]?.serverPacks.length }}
                      </div>
                    </q-tooltip>
                  </q-item-section>
                </q-item>
              </q-list>
            </q-btn-dropdown>
          </q-item-section>

          <q-item-section>
            <q-input
              label-color="accent"
              name="modPackID"
              style="margin-right: 10px;"
              dense rounded outlined readonly
              v-model="modPackID"
              label="ModPack ID"
              hint="ID of an already available ModPack"
            >
              <template v-slot:append>
                <q-icon name="token" color="accent"/>
              </template>
            </q-input>
          </q-item-section>
        </q-item>

        <q-item>
          <q-item-section style="margin-bottom: 20px;">
            <q-btn-dropdown label="RunConfiguration ID" @before-show="refreshRunConfigurationIDs">
              <q-list>
                <q-item v-for="id in runConfigurationIDs" v-bind:key="id" v-close-popup clickable
                        @click="selectedRunConfiguration(id)">
                  <q-item-section>
                    {{ id }}
                    <q-tooltip anchor="bottom right" self="top middle">
                      <div class="row">
                        Minecraft Version: {{ runConfigurations[id]?.minecraftVersion }}
                      </div>
                      <div class="row">
                        Modloader: {{ runConfigurations[id]?.modloader }}
                      </div>
                      <div class="row">
                        Modloader Version: {{ runConfigurations[id]?.modloaderVersion }}
                      </div>
                      <div class="row">
                        Start Args: {{ runConfigurations[id]?.startArgs.join(', ') }}
                      </div>
                      <div class="row">
                        Client Mods: {{ runConfigurations[id]?.clientMods.join(', ') }}
                      </div>
                      <div class="row">
                        Whitelisted Mods: {{
                          runConfigurations[id]?.whitelistedMods.join(', ')
                        }}
                      </div>
                    </q-tooltip>
                  </q-item-section>
                </q-item>
              </q-list>
            </q-btn-dropdown>
          </q-item-section>

          <q-item-section>
            <q-input
              label-color="accent"
              style="margin-right: 10px;"
              dense rounded outlined readonly
              v-model="runConfigID"
              label="RunConfiguration ID"
              hint="ID of an already available RunConfiguration"
            >
              <template v-slot:append>
                <q-icon name="token" color="accent"/>
              </template>
            </q-input>
          </q-item-section>
        </q-item>

        <q-item>
          <q-item-section style="margin-bottom: 20px;">
            <q-btn-dropdown label="Minecraft Version">
              <q-list>
                <q-item v-for="version in minecraftVersions" v-bind:key="version" v-close-popup clickable
                        @click="selectedMinecraft(version)">
                  <q-item-section>
                    {{ version }}
                  </q-item-section>
                </q-item>
              </q-list>
            </q-btn-dropdown>
          </q-item-section>

          <q-item-section>
            <q-input
              label-color="accent"
              name="minecraftVersion"
              style="margin-right: 10px;"
              dense rounded outlined readonly
              v-model="minecraftVersion"
              label="Minecraft Version"
              hint="The Minecraft version your modpack uses."
            >
              <template v-slot:append>
                <q-icon name="pin" color="accent"/>
              </template>
            </q-input>
          </q-item-section>
        </q-item>

        <q-item>
          <q-item-section style="margin-bottom: 20px;">
            <q-btn-dropdown label="Modloader">
              <q-list>
                <q-item v-for="loader in modloaders" v-bind:key="loader" v-close-popup clickable
                        @click="modloaderSelected(loader)">
                  <q-item-section>
                    {{ loader }}
                  </q-item-section>
                </q-item>
              </q-list>
            </q-btn-dropdown>
          </q-item-section>
          <q-item-section>
            <q-input
              label-color="accent"
              name="modloader"
              style="margin-right: 10px;"
              dense rounded outlined readonly
              v-model="modloader"
              label="Modloader"
              hint="The modlaoder your modpack uses."
            >
              <template v-slot:append>
                <q-icon name="pin" color="accent"/>
              </template>
            </q-input>
          </q-item-section>
        </q-item>

        <q-item>
          <q-item-section style="margin-bottom: 20px;">
            <q-btn-dropdown label="Modloader Version">
              <q-list>
                <q-item v-for="version in modloaderVersions" v-bind:key="version" v-close-popup clickable
                        @click="setModloaderVersion(version)">
                  <q-item-section>
                    {{ version }}
                  </q-item-section>
                </q-item>
              </q-list>
            </q-btn-dropdown>
          </q-item-section>
          <q-item-section>
            <q-input
              label-color="accent"
              name="modloaderVersion"
              style="margin-right: 10px;"
              dense rounded outlined readonly
              v-model="modloaderVersion"
              label="Modloader Version"
              hint="The modloader version your modpack uses."
            >
              <template v-slot:append>
                <q-icon name="pin" color="accent"/>
              </template>
            </q-input>
          </q-item-section>
        </q-item>

        <q-separator inset spaced/>

        <q-expansion-item expand-separator label="Customizations" icon="tune">
          <q-item>
            <q-item-section>
              <q-input
                label-color="accent"
                name="startArgs"
                style="margin-right: 10px;"
                filled dense
                type="textarea"
                v-model="startArgs"
                label="Start Arguments"
                hint="JVM flags and start arguments for your server."
              />
            </q-item-section>
          </q-item>

          <q-separator inset spaced/>

          <q-item>
            <q-item-section>
              <q-input
                label-color="accent"
                name="clientMods"
                style="margin-right: 10px;"
                filled dense
                type="textarea"
                v-model="clientMods"
                label="Clientside Mods"
                hint="Clientside mods to exclude from your server pack."
              />
            </q-item-section>
          </q-item>

          <q-separator inset spaced/>

          <q-item>
            <q-item-section>
              <q-input
                label-color="accent"
                name="whiteListMods"
                style="margin-right: 10px;"
                filled dense
                type="textarea"
                v-model="whiteListMods"
                label="Whitelisted Mods"
                hint="Mods to ensure to NOT exclude from your server pack."
              />
            </q-item-section>
          </q-item>
        </q-expansion-item>

        <q-separator inset spaced/>

        <q-item>
          <q-item-section>
            <q-btn label="Submit" type="submit" color="primary"/>
          </q-item-section>
        </q-item>
      </q-form>
    </q-tab-panel>
  </q-tab-panels>

  <q-dialog v-model="zipInfo">
    <q-card flat bordered style="width: 50vw; max-width: 50vw;">
      <q-item>
        <q-item-section>
          <q-item-label>ZIP requirements in detail:</q-item-label>
          <q-item-label caption>
            Short overview on the general structure of accepted, zipped, modpacks.
          </q-item-label>
        </q-item-section>
      </q-item>

      <q-separator/>

      <q-card-section horizontal>
        <q-card-section class="col">
          <q-carousel
            v-model="zipSlide"
            :arrows="zipAutoplay"
            :autoplay="zipAutoplay"
            :navigation="zipAutoplay"
            animated infinite swipeable padding
            control-color="accent"
            transition-next="slide-left"
            transition-prev="slide-right"
            @mouseenter="zipAutoplay = false"
            @mouseleave="zipAutoplay = true"

          >
            <q-carousel-slide :name="1" class="rounded-borders" img-src="~@/assets/invalid_minecraft.webp"/>
            <q-carousel-slide :name="2" class="rounded-borders" img-src="~@/assets/invalid_overrides.webp"/>
            <q-carousel-slide :name="3" class="rounded-borders" img-src="~@/assets/valid1.webp"/>
            <q-carousel-slide :name="4" class="rounded-borders" img-src="~@/assets/valid2.webp"/>
          </q-carousel>
          <q-chip outline>
            {{ zipSlideInfo[zipSlide - 1] }}
          </q-chip>
        </q-card-section>

        <q-separator vertical/>

        <q-card-section class="col-5">
          <div>
            All modpack contents must be in the root of the ZIP-archive. Having either of the
            following in your modpack will
            help ServerPackCreator determine some configurations:
            <ul>
              <li>manifest.json (Overwolf's CurseForge or GDLauncher export)</li>
              <li>minecraftinstance.json (Overwolf's CurseForge)</li>
              <li>config.json (GDLauncher)</li>
              <li>mmc-pack.json & instance.cfg (MultiMC)</li>
            </ul>
            Configurations acquired from said files are:
            <ul>
              <li>Minecraft version</li>
              <li>Modloader</li>
              <li>Modlaoder version</li>
              <li>Modpack/Instance name if available</li>
            </ul>
          </div>
        </q-card-section>
      </q-card-section>

      <q-card-actions align="right">
        <q-btn v-close-popup color="primary" flat label="OK"/>
      </q-card-actions>
    </q-card>

  </q-dialog>
</template>

<script lang="ts">
import {defineComponent, ref} from 'vue';
import {modpacks, runConfigs, versions} from '@/boot/axios';
import {settingsStore} from '@/stores/setting-store';
import {uploadAllowanceStore} from '@/stores/upload-allowance-store';
import {formatInstant} from '@/utils/format';
import {everyPage} from '@/utils/pages';
import UploadAllowanceNotice from '@/components/UploadAllowanceNotice.vue';
import {date, useQuasar, type QRejectedEntry} from 'quasar';
import type {ModPack, RunConfiguration, UploadAnswer, UploadProgress} from '@/types/api';

/** How often an accepted upload's status is asked while it is scanned. */
const UPLOAD_FOLLOW_INTERVAL_MS = 3000;

/** How many status polls in a row may fail before the page stops asking and says the upload's state is unknown. */
const UPLOAD_FOLLOW_MAX_FAILURES = 5;

export default defineComponent({
  name: 'SubmitModPackForm',
  components: {UploadAllowanceNotice},
  computed: {
    date() {
      return date
    }
  },
  setup() {
    const $q = useQuasar();
    const store = settingsStore();
    // Asked before the upload control is offered; the store never rejects, a failure simply offers it.
    const allowance = uploadAllowanceStore();
    void allowance.refresh();
    store.refresh().catch(error => {
      $q.notify({
        timeout: 5000,
        progress: true,
        icon: 'error',
        color: 'negative',
        message: 'Could not retrieve settings: ' + error
      });
    });
    const modloaders = ref<string[]>([]);
    const modloader = ref('');
    const file = ref<File | null>(null);
    const minecraftVersion = ref('');
    const modloaderVersion = ref('');
    const startArgs = ref('');
    const clientMods = ref('');
    const whiteListMods = ref('');
    const minecraftVersions = ref<string[]>([]);
    const fabricVersions = ref<string[]>([]);
    const legacyFabricVersions = ref<string[]>([]);
    const quiltVersions = ref<string[]>([]);
    // Version maps are keyed by Minecraft version; populated from JSON objects, so plain records.
    const forgeVersions = ref<Record<string, string[]>>({});
    const neoForgeVersions = ref<Record<string, string[]>>({});
    const modloaderVersions = ref<string[]>([]);
    const submitted = ref(false);
    const submitEmpty = ref(false);
    const submitResult = ref([]);
    const progress = ref(0);
    const uploading = ref(false);
    const scanning = ref(false);
    // Not reactive: the pending pause, the request in flight and whether the form has gone are read only by the poll.
    const follow: {timer?: ReturnType<typeof setTimeout>, request?: AbortController, ended: boolean} = {ended: false};
    const modPackID = ref<string | number>(0);
    const runConfigID = ref<string | number>(0);
    const tab = ref('upload');
    const modPackIDs = ref<string[]>([]);
    const runConfigurationIDs = ref<string[]>([]);
    // Picked modpacks / run-configs keyed by id; used as dictionaries (bracket access).
    const modPacks = ref<Record<string, ModPack>>({});
    const runConfigurations = ref<Record<string, RunConfiguration>>({});
    const zipInfo = ref(false);
    const zipSlide = ref(1);
    const zipAutoplay = ref(true);
    const zipSlideInfo = ['Not accepted: Only minecraft', 'Not accepted: Only overrides', 'Accepted.', 'Accepted.'];
    return {
      store,
      allowance,
      file,
      minecraftVersion,
      modloader,
      modloaderVersion,
      startArgs,
      clientMods,
      whiteListMods,
      minecraftVersions,
      modloaders,
      fabricVersions,
      legacyFabricVersions,
      quiltVersions,
      forgeVersions,
      neoForgeVersions,
      modloaderVersions,
      submitted,
      submitEmpty,
      submitResult,
      progress,
      uploading,
      scanning,
      follow,
      modPackID,
      runConfigID,
      tab,
      modPackIDs,
      runConfigurationIDs,
      modPacks,
      runConfigurations,
      zipInfo,
      zipSlide,
      zipAutoplay,
      zipSlideInfo
    };
  },
  methods: {
    refreshModPackIDs() {
      everyPage<ModPack>(modpacks, 'all').then(rows => {
        this.modPackIDs = rows.map(modpack => modpack.id);
        rows.forEach(modpack => this.modPacks[modpack.id] = modpack);
      }).catch(error => {
        this.$q.notify({
          timeout: 5000,
          progress: true,
          icon: 'error',
          color: 'negative',
          message: 'Request failed: ' + error
        });
      })
    },
    selectedModPack(id: string | number) {
      this.modPackID = id;
    },
    refreshRunConfigurationIDs() {
      everyPage<RunConfiguration>(runConfigs, 'all').then(rows => {
        this.runConfigurationIDs = rows.map(runconfig => runconfig.id);
        rows.forEach(runConfig => this.runConfigurations[runConfig.id] = runConfig);
      }).catch(error => {
        this.$q.notify({
          timeout: 5000,
          progress: true,
          icon: 'error',
          color: 'negative',
          message: 'Request failed: ' + error
        });
      })
    },
    selectedRunConfiguration(id: string | number) {
      this.runConfigID = id;
      const config = this.runConfigurations[id];
      if (config === undefined) {
        return;
      }
      this.minecraftVersion = config.minecraftVersion;
      this.modloader = config.modloader;
      this.modloaderVersion = config.modloaderVersion;
      this.startArgs = config.startArgs.join(', ');
      this.whiteListMods = config.whitelistedMods.join(', ');
      this.clientMods = config.clientMods.join(', ');
    },
    onSubmitRegeneration(evt: Event) {
      const formData = new FormData(evt.target as HTMLFormElement);
      this.uploading = true;

      modpacks.postForm('generate', formData)
        .then(response => {
          this.$q.notify({
            timeout: 5000,
            progress: true,
            position: 'center',
            icon: 'check',
            color: 'positive',
            message: 'Generation queued for ModPack ID: ' + response.data.modPackId + '. RunConfiguration ID: ' + response.data.runConfigId
          });
          // ZipResponse spells these modPackId/runConfigId; modPackID/runConfigID are undefined and
          // silently cleared the pickers the user had just chosen from.
          this.modPackID = response.data.modPackId;
          this.runConfigID = response.data.runConfigId;
          this.resetForm();
        }).catch(error => {
        this.$q.notify({
          timeout: 5000,
          progress: true,
          position: 'center',
          icon: 'error',
          color: 'negative',
          // The server's reason when it gave one (a 503 says the webservice is resetting), else what axios knows.
          message: 'Request failed: ' + (error.response?.data?.message ?? error)
        });
        // error.data does not exist on an axios error -- the body is error.response.data, and it is
        // absent entirely for a network-level failure, so reading through it threw a TypeError from
        // inside the error handler and the notify above was the last thing that ran.
        this.modPackID = error.response?.data?.modPackId ?? this.modPackID;
        this.runConfigID = error.response?.data?.runConfigId ?? this.runConfigID;
        this.resetForm();
      })
    },
    onSubmit(evt: Event) {
      const formData = new FormData(evt.target as HTMLFormElement);
      this.uploading = true;

      modpacks.postForm('upload', formData, {
        onUploadProgress: progressEvent => {
          this.progress = progressEvent.loaded / (progressEvent.total ? progressEvent.total : progressEvent.loaded)
        }
      }).then(response => {
        this.followUpload((response.data as UploadProgress).uploadId);
      }).catch(error => {
        // A failure without a response (a network error, or a connection the server closed before
        // answering) has no `response`, so every read of the body goes through it optionally.
        this.uploadRefused(error.response?.data, error.message);
      })
    },
    /**
     * Asks where the accepted upload [uploadId] stands, again after a pause while it is scanned, and once it has ended
     * reports its answer as the upload's own. The server forgets an upload an hour after it ended, or when it restarts.
     * A poll that fails says nothing about the upload, which the server goes on with: it is asked again, up to
     * [UPLOAD_FOLLOW_MAX_FAILURES] failures in a row, and only a 404 says the server no longer knows it.
     */
    followUpload(uploadId: string, failures = 0) {
      this.scanning = true;
      const request = new AbortController();
      this.follow.request = request;
      modpacks.get('upload/' + uploadId, {signal: request.signal}).then(response => {
        if (this.follow.ended) {
          return;
        }
        const progress = response.data as UploadProgress;
        if (progress.state === 'SCANNING') {
          this.followAgain(uploadId, 0);
          return;
        }
        this.scanning = false;
        // One decision for the report and for its failure: only a stored status carrying its answer is a stored upload.
        const storedAnswer = progress.state === 'STORED' ? progress.answer ?? null : null;
        try {
          if (storedAnswer) {
            this.uploadStored(storedAnswer);
          } else {
            this.uploadRefused(progress.answer ?? undefined, 'The upload was not accepted.');
          }
        } catch (failure) {
          // Reporting the ended upload failed, not the upload, and the form has to be freed either way.
          this.uploadUnreported(failure, storedAnswer !== null);
        }
      }, error => {
        if (this.follow.ended) {
          return;
        }
        if (error.response?.status === 404) {
          this.uploadAbandoned('upload.lost');
        } else if (failures + 1 < UPLOAD_FOLLOW_MAX_FAILURES) {
          this.followAgain(uploadId, failures + 1);
        } else {
          this.uploadAbandoned('upload.statusUnknown');
        }
      });
    },
    /** Asks for the status of [uploadId] again after the pause, [failures] polls having failed in a row. */
    followAgain(uploadId: string, failures: number) {
      this.follow.timer = setTimeout(() => this.followUpload(uploadId, failures), UPLOAD_FOLLOW_INTERVAL_MS);
    },
    /** Stops following an upload whose outcome the page cannot learn, tells the user why by [messageKey], and frees the form. */
    uploadAbandoned(messageKey: string) {
      this.scanning = false;
      this.$q.notify({
        timeout: 10000,
        progress: true,
        position: 'center',
        icon: 'error',
        color: 'negative',
        message: this.$t(messageKey)
      });
      this.progress = 0;
      this.resetForm();
      void this.allowance.refresh();
    },
    /**
     * Frees the form after the report of an ended upload failed with [failure], then says how it ended: a [stored] upload
     * is in the modpack list, and a refused one stored nothing. The form is freed first, so it is freed even when no
     * notification can be shown, which leaves the console as the only place to say so.
     */
    uploadUnreported(failure: unknown, stored: boolean) {
      this.progress = 0;
      this.resetForm();
      void this.allowance.refresh();
      try {
        this.$q.notify({
          timeout: 10000,
          progress: true,
          position: 'center',
          icon: 'warning',
          color: 'warning',
          message: this.$t(stored ? 'upload.unreported' : 'upload.unreportedRefused', {
            reason: failure instanceof Error ? failure.message : String(failure)
          })
        });
      } catch (notifyFailure) {
        console.error('The result of an ended upload could not be shown:', failure, notifyFailure);
      }
    },
    /** Reports a stored upload, and offers its modpack and run configuration for a regeneration. */
    uploadStored(answer: UploadAnswer) {
      this.$q.notify({
        timeout: 5000,
        progress: true,
        position: 'center',
        icon: 'check',
        color: 'positive',
        message: answer.message + '  ModPack ID: ' + answer.modPackId + '. RunConfiguration ID: ' + answer.runConfigId
      });
      this.progress = 0;
      this.resetForm();
      if (answer.modPackId != null && answer.runConfigId != null) {
        this.delayedRegenPrep(answer.modPackId, answer.runConfigId);
      }
      void this.allowance.refresh();
    },
    /**
     * Reports an upload refused at once or once it had ended, from [body], its answer when there is one, or else from
     * [fallback], the failure's own message. A duplicate's modpack is offered for a regeneration.
     */
    uploadRefused(body: UploadAnswer | undefined, fallback: string) {
      const suffix = body?.modPackId == null ? '' : ' See Modpack ID: ' + body.modPackId;
      this.$q.notify({
        timeout: 10000,
        progress: true,
        position: 'center',
        icon: 'error',
        color: 'negative',
        message: this.answerRefusal(body) ?? 'Upload failed: ' + (body?.message ?? fallback) + suffix
      });
      this.progress = 0;
      this.resetForm();
      if (body?.modPackId != null && body?.runConfigId != null) {
        this.delayedRegenPrep(body.modPackId, body.runConfigId);
        this.tab = 'regeneration';
      }
    },
    /**
     * Takes in what a refused upload's answer says about the allowance, and returns the page's own words for a refusal
     * by the virus scan, a ban or the blacklist: a pause is claimed only when the answer names its end. `null` for any
     * other failure, whose message is shown as the server wrote it.
     */
    answerRefusal(body?: {rejection?: string, retryAfterSeconds?: number, bannedUntil?: string | null}): string | null {
      switch (body?.rejection) {
        case 'HOURLY_LIMIT':
          if (typeof body.retryAfterSeconds === 'number') {
            this.allowance.refusedFor(body.retryAfterSeconds);
          } else {
            void this.allowance.refresh();
          }
          return null;
        case 'BANNED':
          if (body.bannedUntil) {
            this.allowance.bannedUntilAt(body.bannedUntil);
            return this.$t('upload.banned', {time: formatInstant(body.bannedUntil)});
          }
          void this.allowance.refresh();
          return null;
        case 'BLACKLISTED':
          this.allowance.refusedByBlacklist();
          return this.$t('upload.blacklisted');
        case 'THREAT':
          if (body.bannedUntil) {
            this.allowance.bannedUntilAt(body.bannedUntil);
            return this.$t('upload.threatBanned', {time: formatInstant(body.bannedUntil)});
          }
          void this.allowance.refresh();
          return this.$t('upload.threat');
        case 'NOT_SCANNABLE':
          void this.allowance.refresh();
          return this.$t('upload.notScannable');
        case 'SCANNER_UNAVAILABLE':
          void this.allowance.refresh();
          return this.$t('upload.scannerUnavailable');
        case 'QUARANTINE_FULL':
          void this.allowance.refresh();
          return this.$t('upload.quarantineFull');
        default:
          // Tomcat reads at most 2 MiB of a body it refused early and then closes the connection, so the browser
          // may never see the answer: only the allowance says whether the limit or a ban was the reason.
          void this.allowance.refresh();
          return null;
      }
    },
    delayedRegenPrep(modPackId: string | number, runConfigId: string | number) {
      this.refreshModPackIDs();
      this.refreshRunConfigurationIDs();
      this.sleep(2000).then(() => {
        this.selectedModPack(modPackId);
        this.selectedRunConfiguration(runConfigId);
      })
    },
    resetForm() {
      this.file = null;
      this.uploading = false;
    },
    onRejected(rejectedEntries: QRejectedEntry[]) {
      // QFile's @rejected hands back the rejected entries; surface the offending file's name.
      this.$q.notify({
        type: 'negative',
        position: 'center',
        message: `${rejectedEntries[0]?.file.name} is not a ZIP-file`
      });
    },
    setModloaderVersion(version: string) {
      this.modloaderVersion = version;
    },
    selectedMinecraft(version: string) {
      this.minecraftVersion = version;
      this.updateForgeVersions();
      this.updateNeoForgeVersions();
    },
    updateForgeVersions() {
      if (this.modloader === 'Forge') {
        const forgeForMinecraft = this.forgeVersions[this.minecraftVersion];
        if (forgeForMinecraft === undefined) {
          this.modloaderVersions = [];
          this.modloaderVersion = 'N/A';
        } else {
          this.modloaderVersions = forgeForMinecraft;
          this.modloaderVersion = this.modloaderVersions[0] ?? '';
        }
      }
    },
    updateNeoForgeVersions() {
      if (this.modloader === 'NeoForge') {
        const neoForgeForMinecraft = this.neoForgeVersions[this.minecraftVersion];
        if (neoForgeForMinecraft === undefined) {
          this.modloaderVersions = [];
          this.modloaderVersion = 'N/A';
        } else {
          this.modloaderVersions = neoForgeForMinecraft;
          this.modloaderVersion = this.modloaderVersions[0] ?? '';
        }
      }
    },
    modloaderSelected(loader: string) {
      this.modloader = loader;
      switch (this.modloader) {
        case 'Forge':
          this.updateForgeVersions();
          break;

        case 'Fabric':
          this.modloaderVersions = this.fabricVersions;
          this.modloaderVersion = this.modloaderVersions[0] ?? '';
          break;

        case 'Quilt':
          this.modloaderVersions = this.quiltVersions;
          this.modloaderVersion = this.modloaderVersions[0] ?? '';
          break;

        case 'LegacyFabric':
          this.modloaderVersions = this.legacyFabricVersions;
          this.modloaderVersion = this.modloaderVersions[0] ?? '';
          break;

        case 'NeoForge':
          this.updateNeoForgeVersions();
          break;
      }
    },
    sleep(ms: number) {
      return new Promise(resolve => setTimeout(resolve, ms));
    }
  },
  mounted() {
    this.refreshModPackIDs()
    this.refreshRunConfigurationIDs()
    versions.get('all').then(response => {
      this.minecraftVersions = response.data.minecraft;
      this.fabricVersions = response.data.fabric;
      this.legacyFabricVersions = response.data.legacyFabric;
      this.quiltVersions = response.data.quilt;
      this.forgeVersions = response.data.forge;
      this.neoForgeVersions = response.data.neoForge;
      this.modloaders = this.store.supportedModloaders;
      this.minecraftVersion = this.minecraftVersions[0] ?? '';
      this.modloader = this.store.supportedModloaders[0] ?? '';
      this.clientMods = this.store.clientsideMods.join(', ');
      this.whiteListMods = this.store.whitelistMods.join(', ');
      this.startArgs = this.store.aikarsFlags;
      this.modloaderSelected(this.modloader);
    }).catch(error => {
      this.$q.notify({
        timeout: 5000,
        progress: true,
        position: 'center',
        icon: 'error',
        color: 'negative',
        message: 'Could not retrieve versions: ' + error
      });
    });
  },
  beforeUnmount() {
    this.follow.ended = true;
    clearTimeout(this.follow.timer);
    this.follow.request?.abort();
  }
});
</script>

<style>
</style>
