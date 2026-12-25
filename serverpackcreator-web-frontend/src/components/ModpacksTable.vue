<template>
  <q-table class="sticky-header-table" :rows="rows" :columns="columns" row-key="id" title="Modpacks" bordered
           dense no-data-label="No modpacks available (yet)..." :filter="filter"
           no-results-label="The search didn't uncover any results" :pagination="initialPagination" :loading="visible"
           :visible-columns="visibleColumns">
    <template v-slot:loading>
      <q-inner-loading showing color="accent"/>
    </template>

    <template v-slot:top-right>
      <q-input borderless dense debounce="300" v-model="filter" placeholder="Search">
        <template v-slot:append>
          <q-icon name="search"/>
        </template>
      </q-input>
      <q-separator inset spaced/>
      <q-select
        v-model="visibleColumns"
        multiple
        outlined
        dense
        options-dense
        :display-value="$q.lang.table.columns"
        emit-value
        map-options
        :options="columns"
        option-value="name"
        options-cover
        style="min-width: 150px"
      >
        <template v-slot:option="{ itemProps, opt, selected, toggleOption }">
          <q-item v-bind="itemProps">
            <q-item-section>
              <q-item-label>{{ opt.label }}</q-item-label>
            </q-item-section>
            <q-item-section side>
              <q-toggle :model-value="selected" @update:model-value="toggleOption(opt)" />
            </q-item-section>
          </q-item>
        </template>
      </q-select>
    </template>

    <template v-slot:header="props">
      <q-tr :props="props">
        <q-th auto-width>
          <q-btn push size="xs" color="primary" round icon="sync" @click="loadData"/>
        </q-th>
        <q-th v-for="col in props.cols" :key="col.name" :props="props" auto-width>
          <strong>{{ col.label }}</strong>
        </q-th>
      </q-tr>
    </template>

    <template v-slot:body="props">
      <q-tr :props="props">
        <q-td auto-width>
          <q-btn size="sm" color="primary" round dense @click="props.expand = !props.expand"
                 :icon="props.expand ? 'remove' : 'add'" v-if="props.row.serverPacks.length > 0">
            <q-tooltip>
              Click to see available server packs
            </q-tooltip>
          </q-btn>
        </q-td>
        <q-td v-for="col in props.cols" :key="col.name" :props="props" auto-width>
          <span v-if="col.name === 'download'">
            <q-btn :to="'/download/modpack/' + props.row.id" color="info" dense icon="download" round size="sm"
                   @click="props.row.downloads++">
              <q-tooltip>
                Download modpack
              </q-tooltip>
            </q-btn>
          </span>
          <span v-else>
            {{ col.value }}
          </span>
        </q-td>
      </q-tr>
      <q-tr v-show="props.expand" :props="props">
        <q-td colspan="100%" style="max-width: 100vw;" v-if="props.expand" auto-width>
          <ServerPacksTable :id="props.row.id"/>
        </q-td>
      </q-tr>
    </template>
  </q-table>
</template>

<script lang="ts">
import {defineComponent, ref} from 'vue';
import {modpacks} from '@/boot/axios';
import {formatBytes} from '@/utils/format';
import {everyPage} from '@/utils/pages';
import type {ModPack} from '@/types/api';
import {date, type QTableColumn} from 'quasar';
import ServerPacksTable from '@/components/ServerPacksTable.vue';

// `field` is required on QTableColumn; the 'download' column renders via a body-cell slot, so its
// field is inert (kept only to satisfy the type). Typing the array fixes the `align` literals,
// which would otherwise widen to `string` and fail the QTable `columns` prop type.
const columns: QTableColumn[] = [
  {name: 'id', label: 'Modpack ID', field: 'id', sortable: true, align: 'left'},
  {name: 'name', label: 'Name', field: 'name', sortable: false, align: 'left'},
  {name: 'fileID', label: 'File ID', field: 'fileID', sortable: false, align: 'left'},
  {name: 'download', label: 'Download', field: 'download', sortable: false, align: 'center'},
  {name: 'downloads', label: 'Downloads', field: 'downloads', sortable: true, align: 'left'},
  {name: 'projectID', label: 'Project ID', field: 'projectID', sortable: true, align: 'left'},
  {name: 'versionID', label: 'Version ID', field: 'versionID', sortable: true, align: 'left'},
  {name: 'source', label: 'Source', field: 'source', sortable: false, align: 'left'},
  {name: 'status', label: 'Status', field: 'status', sortable: false, align: 'left'},
  {name: 'size', label: 'Size', field: 'size', sortable: false, align: 'left', format: (val) => formatBytes(val)},
  {
    name: 'serverPacks',
    label: 'Server Packs',
    field: 'serverPacks',
    sortable: false,
    align: 'left',
    format: (val) => val.length
  },
  {name: 'sha256', label: 'SHA256 Hash', field: 'sha256', sortable: false, align: 'left'},
  {
    name: 'dateCreated',
    label: 'Date and Time',
    field: 'dateCreated',
    sortable: true,
    align: 'left',
    format: (val) => date.formatDate(val, 'YYYY-MM-DD : HH:mm')
  }
];

export default defineComponent({
  name: 'ModpacksTable',
  components: {ServerPacksTable},
  setup() {
    const visible = ref(true);
    const showSimulatedReturnData = ref(false);
    const filter = ref('');
    return {
      formatBytes,
      visible,
      showSimulatedReturnData,
      filter,
      showTextLoading() {
        visible.value = true;
        showSimulatedReturnData.value = false;

        setTimeout(() => {
          visible.value = false;
          showSimulatedReturnData.value = true;
        }, 3000);
      },
      rows: ref<ModPack[]>([]),
      columns,
      visibleColumns: ref([ 'id', 'name', 'download', 'downloads', 'status', 'size', 'serverPacks', 'sha256', 'dateCreated' ]),
      initialPagination: {
        sortBy: 'id',
        descending: true,
        page: 1,
        rowsPerPage: 25
      }
    };
  },
  methods: {
    loadData() {
      everyPage<ModPack>(modpacks, 'all').then(rows => {
        this.rows = rows;
        this.visible = false;
        this.showSimulatedReturnData = true;
      }).catch(error => {
        this.visible = false;
        this.showSimulatedReturnData = true;
        this.$q.notify({
          timeout: 5000,
          progress: true,
          icon: 'error',
          color: 'negative',
          message: 'Could not retrieve modpacks: ' + error
        });
      });
    }
  },
  mounted() {
    this.loadData();
  }
});
</script>
