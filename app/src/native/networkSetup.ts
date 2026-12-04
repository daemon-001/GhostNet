import type { ConnectionsSnapshot } from './connections';
import type { DiscoverySnapshot } from './discovery';
import type { MeshPeer } from './mesh';
import { modeLabel } from './connectionModes';

export type StepStatus = 'done' | 'working' | 'todo' | 'unknown';
export type StepAction =
  | 'wifi-settings'
  | 'app-settings'
  | 'join-hotspot'
  | 'invite-hotspot';
export type SetupStep = {
  id: 'bluetooth' | 'access' | 'wifi' | 'network' | 'link';
  title: string;
  detail: string;
  status: StepStatus;
  action?: StepAction;
  actionLabel?: string;
  /** True when the person is already reachable, so this step only makes the link faster. */
  optional: boolean;
};

/**
 * What this phone still needs for nearby links. Every status comes from native snapshots; a
 * missing snapshot is `unknown`, never a guess. Android does not let apps switch Wi-Fi or
 * tethering on, so those steps point to system settings instead of claiming a change.
 */
export function setupSteps(input: {
  connections: ConnectionsSnapshot | null;
  discovery: DiscoverySnapshot | null;
  peer?: MeshPeer;
}): SetupStep[] {
  const { connections, discovery, peer } = input;
  const adapter = (mode: string) =>
    connections?.adapters.find(item => item.mode === mode);
  const hotspot = adapter('HOTSPOT');
  const lan = adapter('LOCAL_WIFI');
  const livePath = peer?.connections.find(path => path.online);
  const linked = !!livePath;
  const steps: SetupStep[] = [];

  const bluetooth = connections?.bluetoothOn;
  steps.push({
    id: 'bluetooth',
    title: 'Bluetooth',
    status: bluetooth === undefined ? 'unknown' : bluetooth ? 'done' : 'todo',
    detail:
      bluetooth === undefined
        ? 'Checking this phone.'
        : bluetooth
        ? 'On.'
        : 'Off. GhostNet asks Android to turn it on. Approve the prompt.',
    optional: false,
  });

  const access = discovery?.state;
  const needsAccess =
    access === 'PERMISSION_REQUIRED' || access === 'PERMISSION_DENIED';
  steps.push({
    id: 'access',
    title: 'Nearby devices access',
    status: !discovery ? 'unknown' : needsAccess ? 'todo' : 'done',
    detail: !discovery
      ? 'Checking this phone.'
      : needsAccess
      ? discovery.errorCode === 'PERMISSION_BLOCKED'
        ? 'Blocked. Only you can allow it in app settings. No location is used.'
        : 'Needed to find GhostNet phones. GhostNet will ask. No location is used.'
      : 'Allowed.',
    action:
      discovery?.errorCode === 'PERMISSION_BLOCKED'
        ? 'app-settings'
        : undefined,
    actionLabel: 'Open app settings',
    optional: false,
  });

  const wifi = connections?.wifiOn;
  steps.push({
    id: 'wifi',
    title: 'Wi-Fi',
    status: wifi === undefined ? 'unknown' : wifi ? 'done' : 'todo',
    detail:
      wifi === undefined
        ? 'Checking this phone.'
        : wifi
        ? 'On. No internet is needed.'
        : 'Off. Turn on Wi-Fi for faster, longer links. No internet is needed.',
    action: wifi === false ? 'wifi-settings' : undefined,
    actionLabel: 'Open Wi-Fi settings',
    optional: linked,
  });

  const offered = !!peer && !!connections?.hotspotOffers.includes(peer.id);
  const hosting = hotspot?.state === 'HOSTING';
  const joined = hotspot?.state === 'JOINED';
  const joining =
    hotspot?.state === 'CONNECTING' || hotspot?.state === 'STARTING';
  const onLan = ['READY', 'DISCOVERING', 'CONNECTING', 'CONNECTED'].includes(
    lan?.state ?? '',
  );
  const noNetwork = lan?.detail === 'JOIN_WIFI_FIRST' || wifi === false;
  const networkName = hotspot?.networkName || '';
  let network: Pick<SetupStep, 'status' | 'detail' | 'action' | 'actionLabel'>;
  if (joined || (hosting && hotspot?.detail === 'HUB')) {
    network = {
      status: 'done',
      detail: networkName
        ? `Joined the hotspot “${networkName}”.`
        : 'Joined a hotspot.',
    };
  } else if (hosting) {
    network = peer
      ? {
          status: 'todo',
          detail: `Your hotspot is on. Invite ${peer.name} to join it.`,
          action: 'invite-hotspot',
          actionLabel: `Invite ${peer.name}`,
        }
      : {
          status: 'done',
          detail: networkName
            ? `Hosting “${networkName}” for nearby phones.`
            : 'Hosting a hotspot for nearby phones.',
        };
  } else if (joining) {
    network = { status: 'working', detail: 'Connecting to the hotspot…' };
  } else if (offered && peer) {
    network = {
      status: 'todo',
      detail: `${peer.name} invited you to their Android hotspot.`,
      action: 'join-hotspot',
      actionLabel: `Join ${peer.name}’s hotspot`,
    };
  } else if (onLan) {
    network = {
      status: 'done',
      detail: 'On a Wi-Fi network GhostNet can use.',
    };
  } else if (noNetwork) {
    network = {
      status: 'todo',
      detail:
        'Join an Android hotspot or any Wi-Fi network. Ask a nearby friend to switch on their hotspot, then pick it in Wi-Fi settings.',
      action: 'wifi-settings',
      actionLabel: 'Open Wi-Fi settings',
    };
  } else {
    network = {
      status: connections ? 'todo' : 'unknown',
      detail: connections
        ? 'Not confirmed yet. Join an Android hotspot or a Wi-Fi network.'
        : 'Checking this phone.',
      action: connections ? 'wifi-settings' : undefined,
      actionLabel: 'Open Wi-Fi settings',
    };
  }
  steps.push({
    id: 'network',
    title: 'Shared hotspot or Wi-Fi',
    ...network,
    optional: linked,
  });

  if (peer) {
    const negotiating = peer.connectionState === 'NEGOTIATING';
    steps.push({
      id: 'link',
      title: `Link with ${peer.name}`,
      status: linked ? 'done' : negotiating ? 'working' : 'todo',
      detail: livePath
        ? `Connected via ${modeLabel(livePath.mode)}.`
        : negotiating
        ? 'Agreeing on a connection…'
        : 'No live connection yet. It forms on its own once the steps above are ready.',
      optional: false,
    });
  }
  return steps;
}

export function setupProgress(steps: SetupStep[]): {
  done: number;
  total: number;
} {
  const required = steps.filter(step => !step.optional);
  return {
    done: required.filter(step => step.status === 'done').length,
    total: required.length,
  };
}
