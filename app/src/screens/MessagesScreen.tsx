import React, { useMemo } from 'react';
import { FadeIn, PressableScale, stagger } from '../components/Motion';
import { Pressable, StyleSheet, Text, View } from 'react-native';
import { Button } from '../components/Button';
import { GhostMark } from '../components/GhostMark';
import { MeshError, MeshLoading, messageStatus } from '../components/MeshUI';
import { Icon } from '../components/Icon';
import { broadcastFeed, senderName, senderTag } from '../native/broadcast';
import { connectContact } from '../native/mesh';
import { useMeshStore } from '../state/meshStore';
import { colors } from '../theme/colors';

export function MessagesScreen({
  onNearby,
  onChat,
  onBroadcast,
}: {
  onNearby: () => void;
  onChat: (id: string) => void;
  onBroadcast: () => void;
}) {
  const snapshot = useMeshStore(state => state.snapshot);
  const busy = useMeshStore(state => state.busy);
  const act = useMeshStore(state => state.act);
  const latest = useMemo(() => {
    const byPeer = new Map<
      string,
      NonNullable<typeof snapshot>['messages'][number]
    >();
    for (const message of snapshot?.messages ?? [])
      if (!message.emergency && !byPeer.has(message.peerId))
        byPeer.set(message.peerId, message);
    return byPeer;
  }, [snapshot]);
  const lastBroadcast = useMemo(
    () => broadcastFeed(snapshot).pop(),
    [snapshot],
  );
  const requests =
    snapshot?.peers.filter(
      peer =>
        peer.confirmedRemote &&
        !peer.confirmedLocal &&
        peer.trust !== 'BLOCKED',
    ) ?? [];
  const conversations = (snapshot?.peers ?? [])
    .filter(
      peer =>
        !requests.some(request => request.id === peer.id) &&
        (peer.trust === 'TRUSTED' ||
          peer.confirmedLocal ||
          latest.has(peer.id)),
    )
    .sort(
      (a, b) =>
        (latest.get(b.id)?.createdAt ?? 0) - (latest.get(a.id)?.createdAt ?? 0),
    );
  return (
    <>
      <View style={styles.heading}>
        <View style={styles.flex}>
          <Text accessibilityRole="header" style={styles.title}>
            Messages.
          </Text>
          <Text style={styles.subtitle}>Your people. Every connection.</Text>
        </View>
        <Pressable
          accessibilityRole="button"
          accessibilityLabel="Find people to message"
          onPress={onNearby}
          style={styles.newButton}
        >
          <Text style={styles.plus}>+</Text>
        </Pressable>
      </View>
      <MeshError />
      {!snapshot ? <MeshLoading /> : null}
      {snapshot ? (
        <PressableScale
          accessibilityRole="button"
          accessibilityLabel="Open nearby broadcast chat"
          onPress={onBroadcast}
          style={({ pressed }) => [
            styles.pinned,
            pressed ? styles.pressed : null,
          ]}
        >
          <View style={styles.broadcastBadge}>
            <Icon name="broadcast" color={colors.emergency} />
          </View>
          <View style={styles.flex}>
            <View style={styles.nameRow}>
              <Text numberOfLines={1} style={styles.name}>
                Nearby broadcast
              </Text>
              {lastBroadcast && !snapshot.emergencyMuted ? (
                <Text style={styles.time}>
                  {new Date(lastBroadcast.createdAt).toLocaleTimeString(
                    undefined,
                    { hour: 'numeric', minute: '2-digit' },
                  )}
                </Text>
              ) : null}
            </View>
            <Text numberOfLines={1} style={styles.preview}>
              {snapshot.emergencyMuted
                ? 'Muted in Network controls'
                : lastBroadcast
                ? `${senderName(snapshot, lastBroadcast)} ${senderTag(
                    lastBroadcast.sender,
                  )}: ${lastBroadcast.body}`
                : 'Public chat for phones in range'}
            </Text>
            <Text style={styles.meta}>Public · not encrypted</Text>
          </View>
          <Icon name="arrow" />
        </PressableScale>
      ) : null}
      {requests.length ? (
        <View style={styles.requests}>
          <Text style={styles.sectionTitle}>Connection requests</Text>
          {requests.map(peer => (
            <View key={peer.id} style={styles.request}>
              <View style={styles.row}>
                <View style={styles.avatar}>
                  <Text style={styles.initial}>
                    {Array.from(peer.name)[0].toUpperCase()}
                  </Text>
                </View>
                <View style={styles.flex}>
                  <Text style={styles.name}>{peer.name}</Text>
                  <Text style={styles.meta}>
                    {peer.connected
                      ? 'Wants to connect with you'
                      : 'Open GhostNet on both phones to accept'}
                  </Text>
                </View>
              </View>
              <View style={styles.requestActions}>
                <View style={styles.flex}>
                  <Button
                    label={'Accept ' + peer.name}
                    disabled={busy || !peer.connected}
                    onPress={() => act(() => connectContact(peer.id, true))}
                  />
                </View>
                <View style={styles.flex}>
                  <Button
                    label={'Decline ' + peer.name}
                    disabled={busy}
                    variant="secondary"
                    onPress={() => act(() => connectContact(peer.id, false))}
                  />
                </View>
              </View>
            </View>
          ))}
        </View>
      ) : null}
      {conversations.length ? (
        <View style={styles.list}>
          {conversations.map((peer, index) => {
            const last = latest.get(peer.id);
            const online = peer.connectionState === 'CONNECTED';
            return (
              <FadeIn key={peer.id} delay={stagger(index)}>
                <PressableScale
                  accessibilityRole="button"
                  accessibilityLabel={'Open conversation with ' + peer.name}
                  onPress={() => onChat(peer.id)}
                  style={({ pressed }) => [
                    styles.conversation,
                    pressed ? styles.pressed : null,
                  ]}
                >
                  <View style={styles.avatar}>
                    <Text style={styles.initial}>
                      {Array.from(peer.name)[0].toUpperCase()}
                    </Text>
                    {online ? <View style={styles.presence} /> : null}
                  </View>
                  <View style={styles.flex}>
                    <View style={styles.nameRow}>
                      <Text numberOfLines={1} style={styles.name}>
                        {peer.name}
                      </Text>
                      {last ? (
                        <Text style={styles.time}>
                          {new Date(last.createdAt).toLocaleTimeString(
                            undefined,
                            { hour: 'numeric', minute: '2-digit' },
                          )}
                        </Text>
                      ) : null}
                    </View>
                    <Text numberOfLines={1} style={styles.preview}>
                      {last
                        ? (last.outgoing ? 'You: ' : '') + last.body
                        : peer.confirmedLocal && peer.trust !== 'TRUSTED'
                        ? 'Waiting for their acceptance'
                        : 'Say hello.'}
                    </Text>
                    <Text numberOfLines={1} style={styles.meta}>
                      {last?.outgoing
                        ? messageStatus(last.state) + (online ? ' · ' : '')
                        : ''}
                      {online
                        ? (peer.preference === 'AUTO' ? 'Auto · ' : '') +
                          peer.transport
                        : !last?.outgoing
                        ? 'Messages can wait for a connection'
                        : ''}
                    </Text>
                  </View>
                  <Icon name="arrow" />
                </PressableScale>
              </FadeIn>
            );
          })}
        </View>
      ) : snapshot && !requests.length ? (
        <View style={styles.empty}>
          <GhostMark size={72} dim />
          <Text style={styles.emptyTitle}>A quiet beginning.</Text>
          <Text style={styles.emptyText}>
            Find someone nearby and accept the connection on both phones. Your
            first hello starts there.
          </Text>
          <Button label="Explore nearby devices" onPress={onNearby} />
        </View>
      ) : null}
    </>
  );
}
const styles = StyleSheet.create({
  heading: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: 16,
    paddingVertical: 6,
  },
  flex: { flex: 1, gap: 5 },
  title: {
    fontSize: 34,
    lineHeight: 42,
    fontWeight: '600',
    color: colors.text,
    letterSpacing: -1.2,
  },
  subtitle: { fontSize: 14, lineHeight: 22, color: colors.textMuted },
  newButton: {
    width: 48,
    height: 48,
    borderRadius: 17,
    backgroundColor: colors.accentSoft,
    alignItems: 'center',
    justifyContent: 'center',
  },
  plus: { fontSize: 28, color: colors.accentText, fontWeight: '400' },
  sectionTitle: {
    color: colors.accentText,
    fontSize: 13,
    fontWeight: '600',
    marginBottom: 4,
  },
  pinned: {
    minHeight: 88,
    flexDirection: 'row',
    alignItems: 'center',
    gap: 13,
    padding: 16,
    borderRadius: 22,
    backgroundColor: colors.surface,
    borderWidth: 1,
    borderColor: colors.emergency,
  },
  broadcastBadge: {
    width: 50,
    height: 50,
    borderRadius: 18,
    borderWidth: 1,
    borderColor: colors.emergency,
    alignItems: 'center',
    justifyContent: 'center',
  },
  requests: { gap: 12 },
  request: {
    borderRadius: 20,
    padding: 16,
    backgroundColor: colors.surface,
    gap: 16,
    borderWidth: 1,
    borderColor: colors.border,
  },
  row: { flexDirection: 'row', alignItems: 'center', gap: 12 },
  requestActions: { flexDirection: 'row', gap: 10 },
  list: {
    borderRadius: 22,
    backgroundColor: colors.surface,
    paddingHorizontal: 16,
  },
  conversation: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: 13,
    paddingVertical: 18,
    minHeight: 100,
    borderBottomWidth: 1,
    borderColor: colors.border,
  },
  avatar: {
    width: 50,
    height: 50,
    borderRadius: 18,
    backgroundColor: colors.accentSoft,
    alignItems: 'center',
    justifyContent: 'center',
  },
  initial: { fontSize: 21, color: colors.accentText, fontWeight: '600' },
  presence: {
    position: 'absolute',
    right: -1,
    bottom: -1,
    width: 12,
    height: 12,
    borderRadius: 6,
    borderWidth: 3,
    borderColor: colors.surface,
    backgroundColor: colors.success,
  },
  nameRow: {
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'space-between',
    gap: 10,
  },
  name: { color: colors.text, fontSize: 17, fontWeight: '600', flexShrink: 1 },
  time: { color: colors.textMuted, fontSize: 11 },
  preview: { color: colors.textMuted, fontSize: 14, lineHeight: 21 },
  meta: { color: colors.textMuted, fontSize: 12, lineHeight: 18 },
  empty: {
    alignItems: 'center',
    gap: 18,
    backgroundColor: colors.surface,
    padding: 26,
    borderRadius: 24,
    borderWidth: 1,
    borderColor: colors.border,
  },
  emptyTitle: { color: colors.text, fontSize: 22, fontWeight: '600' },
  emptyText: {
    color: colors.textMuted,
    fontSize: 15,
    lineHeight: 25,
    textAlign: 'center',
  },
  pressed: { opacity: 0.65 },
});
