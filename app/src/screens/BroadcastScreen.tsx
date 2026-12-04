import React, { memo, useCallback, useMemo, useRef, useState } from 'react';
import {
  ActivityIndicator,
  FlatList,
  Pressable,
  StyleSheet,
  Text,
  TextInput,
  View,
} from 'react-native';
import { Button } from '../components/Button';
import { GhostMark } from '../components/GhostMark';
import { Icon } from '../components/Icon';
import { MeshError, messageStatus } from '../components/MeshUI';
import { FadeIn } from '../components/Motion';
import { broadcastFeed, senderName, senderTag } from '../native/broadcast';
import { meshError, sendEmergency, utf8Length } from '../native/mesh';
import { useIdentityStore } from '../state/identityStore';
import type { MeshMessage } from '../native/mesh';
import { useMeshStore } from '../state/meshStore';
import { colors } from '../theme/colors';

const LIMIT = 280;
/** Name tints, picked from the sender tag so one sender keeps one colour. */
const tints = [
  '#B8AAFF',
  '#8FE0BF',
  '#8FC8FF',
  '#F2A8D6',
  '#FFD28F',
  '#A8F0F2',
] as const;

function tint(senderId: string): string {
  return tints[parseInt(senderId.slice(0, 4), 16) % tints.length] ?? tints[0];
}
function sameDay(a: number, b: number) {
  return new Date(a).toDateString() === new Date(b).toDateString();
}
function dayLabel(timestamp: number) {
  const today = new Date();
  if (sameDay(timestamp, today.getTime())) return 'Today';
  today.setDate(today.getDate() - 1);
  if (sameDay(timestamp, today.getTime())) return 'Yesterday';
  return new Date(timestamp).toLocaleDateString(undefined, {
    month: 'short',
    day: 'numeric',
  });
}
function wait(seconds: number) {
  const m = Math.floor(seconds / 60);
  return `${m}:${String(seconds % 60).padStart(2, '0')}`;
}

const Bubble = memo(function BroadcastBubble({
  message,
  name,
  day,
}: {
  message: MeshMessage;
  name: string;
  day: string;
}) {
  const tag = senderTag(message.sender);
  const color = tint(message.sender);
  const time = new Date(message.createdAt).toLocaleTimeString(undefined, {
    hour: 'numeric',
    minute: '2-digit',
  });
  const fresh = useRef(Date.now() - message.createdAt < 4000).current;
  const content = (
    <View style={styles.item}>
      {day ? (
        <View style={styles.dateRow}>
          <View style={styles.rule} />
          <Text style={styles.date}>{day}</Text>
          <View style={styles.rule} />
        </View>
      ) : null}
      <View
        style={[styles.line, message.outgoing ? styles.lineOwn : null]}
        accessibilityLabel={`${name} ${tag}, ${time}. ${message.body}`}
        accessible
      >
        <View
          style={[styles.bubble, message.outgoing ? styles.own : styles.theirs]}
        >
          <View style={styles.who}>
            <Text numberOfLines={1} style={[styles.name, { color }]}>
              {name}
            </Text>
            <Text style={styles.tag}>{tag}</Text>
          </View>
          <Text selectable style={styles.body}>
            {message.body}
          </Text>
          <Text style={styles.meta}>
            {time}
            {message.outgoing ? ` · ${messageStatus(message.state)}` : ''}
          </Text>
        </View>
      </View>
    </View>
  );
  return fresh ? <FadeIn distance={8}>{content}</FadeIn> : content;
});

export function BroadcastScreen({
  onBack,
  onControls,
}: {
  onBack: () => void;
  onControls: () => void;
}) {
  const snapshot = useMeshStore(state => state.snapshot);
  const ownName = useIdentityStore(state => state.snapshot?.displayName);
  const act = useMeshStore(state => state.act);
  const busy = useMeshStore(state => state.busy);
  const error = useMeshStore(
    state => state.errorCode ?? state.snapshot?.errorCode,
  );
  const clearError = useMeshStore(state => state.clearError);
  const [text, setText] = useState('');
  const [review, setReview] = useState(false);
  const list = useRef<FlatList<MeshMessage>>(null);
  const waiting = snapshot?.broadcastWaitSeconds ?? 0;
  const bytes = utf8Length(text);
  const muted = snapshot?.emergencyMuted ?? false;
  const feed = useMemo(
    () => (muted ? [] : broadcastFeed(snapshot).slice(-100).reverse()),
    [snapshot, muted],
  );
  const canReview =
    !busy && !!snapshot && !!text.trim() && bytes <= LIMIT && waiting === 0;
  const render = useCallback(
    ({ item, index }: { item: MeshMessage; index: number }) => {
      const older = feed[index + 1];
      const day =
        !older || !sameDay(older.createdAt, item.createdAt)
          ? dayLabel(item.createdAt)
          : '';
      return (
        <Bubble
          message={item}
          name={senderName(snapshot, item, ownName)}
          day={day}
        />
      );
    },
    [feed, snapshot, ownName],
  );
  async function confirm() {
    if (await act(() => sendEmergency(text))) {
      setText('');
      setReview(false);
      list.current?.scrollToOffset({ offset: 0, animated: true });
    }
  }
  return (
    <View style={styles.screen}>
      <View style={styles.toolbar}>
        <Pressable
          accessibilityRole="button"
          accessibilityLabel="Back to conversations"
          onPress={onBack}
          style={styles.back}
        >
          <View style={styles.backArrow} />
        </Pressable>
        <View style={styles.badge}>
          <Icon name="broadcast" color={colors.emergency} />
        </View>
        <View style={styles.titles}>
          <Text accessibilityRole="header" style={styles.title}>
            Nearby broadcast
          </Text>
          <Text style={styles.subtitle}>
            Public chat for phones in range · not encrypted
          </Text>
        </View>
      </View>
      {muted ? (
        <View style={styles.empty}>
          <GhostMark size={52} dim />
          <Text style={styles.emptyTitle}>Broadcasts are muted</Text>
          <Text style={styles.emptyText}>
            Public reports are hidden and not forwarded. Turn this off in
            Network controls to read and send broadcasts.
          </Text>
          <Button label="Open Network controls" onPress={onControls} />
        </View>
      ) : (
        <FlatList
          ref={list}
          inverted
          data={feed}
          renderItem={render}
          keyExtractor={item => item.sender + ':' + item.id}
          contentContainerStyle={[
            styles.messages,
            feed.length === 0 ? styles.emptyContainer : null,
          ]}
          keyboardShouldPersistTaps="handled"
          keyboardDismissMode="on-drag"
          ListFooterComponent={
            <View style={styles.notice}>
              <Text style={styles.noticeText}>
                Anyone in range can read this chat, and reports are unverified.
                Names are chosen by senders. The # code is the first 4
                characters of the sender’s identity fingerprint. It helps tell
                people apart but does not prove who they are.
              </Text>
            </View>
          }
          ListEmptyComponent={
            snapshot ? (
              <View style={styles.empty}>
                <GhostMark size={52} dim />
                <Text style={styles.emptyTitle}>Nothing nearby yet</Text>
                <Text style={styles.emptyText}>
                  Broadcasts from GhostNet phones in range appear here. Yours
                  can reach phones within radio range and relays, with no
                  delivery guarantee.
                </Text>
              </View>
            ) : (
              <ActivityIndicator
                accessibilityLabel="Loading broadcasts"
                color={colors.accentText}
              />
            )
          }
        />
      )}
      {error ? (
        <View style={styles.errorRow}>
          <Text accessibilityLiveRegion="polite" style={styles.errorText}>
            {meshError(error)}
          </Text>
          <Pressable
            accessibilityRole="button"
            accessibilityLabel="Dismiss broadcast error"
            onPress={clearError}
            style={styles.errorClose}
          >
            <Icon name="close" color={colors.errorText} />
          </Pressable>
        </View>
      ) : null}
      {muted ? null : (
        <View style={styles.composer}>
          {review ? (
            <View style={styles.review}>
              <Text style={styles.reviewTag}>PUBLIC · NOT ENCRYPTED</Text>
              <Text style={styles.reviewText}>
                Phones nearby will read “{text.trim()}”. It expires after one
                hour and is not an emergency-service alert.
              </Text>
              <View style={styles.reviewActions}>
                <View style={styles.flex}>
                  <Button
                    label={busy ? 'Queuing…' : 'Confirm public broadcast'}
                    disabled={busy}
                    onPress={confirm}
                  />
                </View>
                <View style={styles.flex}>
                  <Button
                    label="Keep editing"
                    variant="secondary"
                    disabled={busy}
                    onPress={() => setReview(false)}
                  />
                </View>
              </View>
            </View>
          ) : (
            <>
              <View style={styles.composeRow}>
                <TextInput
                  accessibilityLabel="Broadcast text"
                  value={text}
                  onChangeText={value => {
                    setText(value);
                    setReview(false);
                  }}
                  multiline
                  editable={!busy}
                  placeholder="Say something to everyone nearby…"
                  placeholderTextColor={colors.textMuted}
                  style={styles.input}
                  textAlignVertical="center"
                />
                <Pressable
                  accessibilityRole="button"
                  accessibilityLabel="Review broadcast"
                  accessibilityState={{ disabled: !canReview }}
                  disabled={!canReview}
                  onPress={() => setReview(true)}
                  style={({ pressed }) => [
                    styles.send,
                    !canReview ? styles.disabled : null,
                    pressed ? styles.pressed : null,
                  ]}
                >
                  <Icon name="arrow" color={colors.onAccent} />
                </Pressable>
              </View>
              <View style={styles.status}>
                <Text
                  accessibilityLiveRegion="polite"
                  style={[
                    styles.statusText,
                    bytes > LIMIT ? styles.failure : null,
                  ]}
                >
                  {waiting > 0
                    ? `You can broadcast again in ${wait(waiting)}.`
                    : `${bytes} / ${LIMIT} bytes · you review before it is sent`}
                </Text>
              </View>
            </>
          )}
          <MeshError />
        </View>
      )}
    </View>
  );
}

const styles = StyleSheet.create({
  screen: { flex: 1, backgroundColor: colors.background },
  toolbar: {
    paddingHorizontal: 18,
    paddingVertical: 12,
    flexDirection: 'row',
    alignItems: 'center',
    gap: 12,
    borderBottomWidth: 1,
    borderColor: colors.border,
    minHeight: 72,
  },
  back: {
    width: 44,
    height: 48,
    alignItems: 'center',
    justifyContent: 'center',
  },
  backArrow: {
    width: 11,
    height: 11,
    borderLeftWidth: 2,
    borderBottomWidth: 2,
    borderColor: colors.accentText,
    transform: [{ rotate: '45deg' }],
  },
  badge: {
    width: 44,
    height: 44,
    borderRadius: 15,
    borderWidth: 1,
    borderColor: colors.emergency,
    alignItems: 'center',
    justifyContent: 'center',
  },
  titles: { flex: 1, gap: 3 },
  title: {
    color: colors.text,
    fontSize: 20,
    fontWeight: '700',
    letterSpacing: -0.5,
  },
  subtitle: { color: colors.textMuted, fontSize: 12, lineHeight: 18 },
  messages: { paddingHorizontal: 14, paddingVertical: 12, gap: 4 },
  emptyContainer: { flexGrow: 1, justifyContent: 'center' },
  item: { gap: 8, marginVertical: 5 },
  dateRow: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: 10,
    marginVertical: 10,
  },
  rule: { flex: 1, height: 1, backgroundColor: colors.border },
  date: { color: colors.textMuted, fontSize: 11 },
  line: { flexDirection: 'row', alignItems: 'flex-end', gap: 8 },
  lineOwn: { flexDirection: 'row-reverse' },
  bubble: {
    maxWidth: '80%',
    borderRadius: 18,
    paddingHorizontal: 14,
    paddingVertical: 10,
    gap: 4,
  },
  theirs: {
    backgroundColor: colors.surface,
    borderBottomLeftRadius: 6,
    borderWidth: 1,
    borderColor: colors.border,
  },
  own: { backgroundColor: colors.accentSoft, borderBottomRightRadius: 6 },
  who: { flexDirection: 'row', alignItems: 'baseline', gap: 6 },
  name: { fontSize: 13, fontWeight: '700', flexShrink: 1 },
  tag: {
    color: colors.textMuted,
    fontSize: 12,
    fontWeight: '600',
    fontVariant: ['tabular-nums'],
  },
  body: { color: colors.text, fontSize: 16, lineHeight: 23 },
  meta: { color: colors.textMuted, fontSize: 11, alignSelf: 'flex-end' },
  notice: {
    marginTop: 8,
    marginBottom: 6,
    padding: 14,
    borderRadius: 16,
    backgroundColor: colors.surface,
    borderWidth: 1,
    borderColor: colors.border,
  },
  noticeText: { color: colors.textMuted, fontSize: 12, lineHeight: 19 },
  empty: { alignItems: 'center', gap: 14, padding: 28 },
  emptyTitle: { color: colors.text, fontSize: 20, fontWeight: '600' },
  emptyText: {
    color: colors.textMuted,
    fontSize: 14,
    lineHeight: 22,
    textAlign: 'center',
  },
  errorRow: {
    flexDirection: 'row',
    alignItems: 'center',
    paddingLeft: 18,
    backgroundColor: colors.surface,
  },
  errorText: { flex: 1, color: colors.errorText, fontSize: 13, lineHeight: 20 },
  errorClose: {
    width: 48,
    height: 48,
    alignItems: 'center',
    justifyContent: 'center',
  },
  composer: {
    paddingHorizontal: 14,
    paddingTop: 10,
    paddingBottom: 8,
    gap: 6,
    borderTopWidth: 1,
    borderColor: colors.border,
    backgroundColor: colors.background,
  },
  composeRow: { flexDirection: 'row', alignItems: 'flex-end', gap: 10 },
  input: {
    flex: 1,
    minHeight: 52,
    maxHeight: 140,
    color: colors.text,
    fontSize: 16,
    backgroundColor: colors.surface,
    borderRadius: 20,
    borderWidth: 1,
    borderColor: colors.border,
    paddingHorizontal: 16,
    paddingVertical: 12,
  },
  send: {
    width: 52,
    height: 52,
    borderRadius: 26,
    backgroundColor: colors.accent,
    alignItems: 'center',
    justifyContent: 'center',
  },
  disabled: { opacity: 0.4 },
  pressed: { opacity: 0.75 },
  status: { minHeight: 20, justifyContent: 'center', paddingHorizontal: 4 },
  statusText: { color: colors.textMuted, fontSize: 12, lineHeight: 18 },
  failure: { color: colors.errorText },
  review: {
    gap: 10,
    padding: 14,
    borderRadius: 18,
    borderWidth: 1,
    borderColor: colors.emergency,
    backgroundColor: colors.surface,
  },
  reviewTag: {
    color: colors.emergency,
    fontSize: 11,
    fontWeight: '700',
    letterSpacing: 1.4,
  },
  reviewText: { color: colors.text, fontSize: 14, lineHeight: 22 },
  reviewActions: { flexDirection: 'row', gap: 10 },
  flex: { flex: 1 },
});
