import { requireOptionalNativeModule } from "expo";
import { useGT } from "gt-react-native";
import { useEffect, useState } from "react";
import { Alert, Platform, View } from "react-native";
import { AppText } from "../../src/components/ui/AppText";
import { Button } from "../../src/components/ui/Button";
import { ConnectionFormField } from "../../src/features/connection/ConnectionFormField";

const providers = { tailscale: "Tailscale", wireguard: "WireGuard" };
type Provider = keyof typeof providers;
type Tunnel = {
  profiles(): Array<{
    id: string;
    label: string;
    address: string;
    target: string;
    provider: string;
    state: string;
    enabled: boolean;
    selected: boolean;
  }>;
  connect(
    provider: Provider,
    target: string,
    profile: string,
    label: string,
    address: string,
    backup: boolean,
  ): Promise<void>;
  configure(id: string, action: string): Promise<void>;
  connectFile(
    target: string,
    uri: string,
    label: string,
    address: string,
    backup: boolean,
  ): Promise<void>;
};

function tailscaleTarget(input: string) {
  try {
    const url = new URL(input.includes("://") ? input : "https://" + input);
    if (
      url.protocol !== "https:" ||
      url.username ||
      url.password ||
      !url.hostname.endsWith(".ts.net")
    )
      return "";
    return url.hostname + ":" + (url.port || "443");
  } catch {
    return "";
  }
}

export function PrivateNetwork({ host }: { readonly host: string }) {
  const tunnel =
    Platform.OS === "android" ? requireOptionalNativeModule<Tunnel>("T3PrivateNetwork") : null;
  return tunnel ? <Controls tunnel={tunnel} suggested={tailscaleTarget(host)} /> : null;
}

function Controls({ tunnel, suggested }: { readonly tunnel: Tunnel; readonly suggested: string }) {
  const gt = useGT();
  const [items, setItems] = useState(() => tunnel.profiles());
  const [label, setLabel] = useState("");
  const [alias, setAlias] = useState("");
  const [backup, setBackup] = useState("");
  useEffect(() => {
    const timer = setInterval(() => setItems(tunnel.profiles()), 2000);
    return () => clearInterval(timer);
  }, [tunnel]);
  async function configure(id: string, action: string) {
    try {
      await tunnel.configure(id, action);
      setItems(tunnel.profiles());
    } catch {
      setFailed(true);
    }
  }
  const [open, setOpen] = useState(false);
  const [provider, setProvider] = useState<Provider>("tailscale");
  const [target, setTarget] = useState("");
  const [profile, setProfile] = useState("");
  const [file, setFile] = useState<{ name: string; uri: string } | null>(null);
  const [fileError, setFileError] = useState(false);
  async function pickFile() {
    setFileError(false);
    setFailed(false);
    try {
      const { getDocumentAsync } = await import("expo-document-picker");
      const result = await getDocumentAsync({
        type: "*/*",
        multiple: false,
        copyToCacheDirectory: false,
      });
      if (result.canceled) return;
      const asset = result.assets[0];
      if (!asset || !/\.conf$/i.test(asset.name) || (asset.size ?? 0) > 16384) {
        setFileError(true);
        return;
      }
      setProfile("");
      setFile({ name: asset.name, uri: asset.uri });
    } catch {
      setFileError(true);
    }
  }
  const [busy, setBusy] = useState(false);
  const [failed, setFailed] = useState(false);

  async function toggle(browserTarget?: string) {
    setBusy(true);
    setFailed(false);
    try {
      const dest = browserTarget || target.trim();
      const address = backup || (alias ? dest.slice(0, dest.lastIndexOf(":") + 1) + alias : dest);
      const args = [label.trim(), address, !!backup] as const;
      if (browserTarget) await tunnel.connect("tailscale", browserTarget, "", ...args);
      else if (provider === "wireguard" && file) await tunnel.connectFile(dest, file.uri, ...args);
      else await tunnel.connect(provider, dest, profile.trim(), ...args);
      setBackup("");
      setAlias("");
      setLabel("");
      setTarget("");
      setFile(null);
      setOpen(false);
    } catch {
      setFailed(true);
    } finally {
      setItems(tunnel.profiles());
      setProfile("");
      setBusy(false);
    }
  }

  return (
    <View className="gap-3">
      {items.map((item) => (
        <View className="gap-1" key={item.id}>
          <AppText selectable>
            {item.label} / {item.selected ? gt`In use` : item.state}
          </AppText>
          <AppText selectable>
            {item.provider} / {item.target}
            {item.target !== item.address ? " -> " + item.address : ""}
          </AppText>
          {open ? (
            <View className="flex-row flex-wrap gap-2">
              <Button
                tone="secondary"
                label={item.enabled ? gt`Pause` : gt`Resume`}
                onPress={() => void configure(item.id, item.enabled ? "pause" : "resume")}
              />
              <Button
                tone="secondary"
                label={backup === item.address ? gt`Cancel backup` : gt`Add backup`}
                onPress={() => {
                  setBackup(backup === item.address ? "" : item.address);
                  setAlias("");
                }}
              />
              <Button
                tone="text"
                label={gt`Forget`}
                onPress={() =>
                  Alert.alert(gt`Forget this network?`, item.label, [
                    { text: gt`Cancel` },
                    {
                      text: gt`Forget`,
                      style: "destructive",
                      onPress: () => void configure(item.id, "remove"),
                    },
                  ])
                }
              />
            </View>
          ) : null}
        </View>
      ))}
      {!open && !items.some((item) => item.address === suggested) ? (
        <>
          <AppText selectable>
            {suggested || gt`Scan your T3 QR code below to fill in the Tailscale address.`}
          </AppText>
          <Button
            label={busy ? gt`Connecting to Tailscale...` : gt`Sign in with Tailscale`}
            disabled={busy}
            onPress={() => {
              if (suggested) void toggle(suggested);
              else {
                setProvider("tailscale");
                setTarget("");
                setProfile("");
                setOpen(true);
              }
            }}
          />
        </>
      ) : null}
      {items.some((item) => item.selected) && !open ? (
        <AppText>{gt`Network ready. Scan a fresh QR code, then tap Pair with T3.`}</AppText>
      ) : null}
      <Button
        tone="secondary"
        label={open ? gt`Close network settings` : gt`Manage networks / Tailscale / WireGuard`}
        disabled={busy}
        onPress={() => {
          setOpen(!open);
          setBackup("");
          setLabel("");
          setAlias("");
          setProvider("wireguard");
          setTarget("");
          setFile(null);
          setFileError(false);
          setProfile("");
          setFailed(false);
          setItems(tunnel.profiles());
        }}
      />
      {open ? (
        <>
          <AppText>
            {backup
              ? gt`Backup for ${{ address: backup }}. Use only another route to the same trusted server.`
              : gt`New profile automatically connects when T3 starts`}
          </AppText>
          <ConnectionFormField
            label={gt`Profile name`}
            value={label}
            onChangeText={setLabel}
            placeholder="Home"
          />
          <View className="flex-row gap-2">
            {Object.entries(providers).map(([id, name]) => (
              <Button
                key={id}
                label={name}
                disabled={busy}
                tone={provider === id ? "primary" : "secondary"}
                onPress={() => {
                  setProvider(id as Provider);
                  setFile(null);
                  setFileError(false);
                  setProfile("");
                  setTarget(id === "tailscale" ? suggested : "");
                  setFailed(false);
                }}
              />
            ))}
          </View>
          <ConnectionFormField
            label={gt`Server host and port`}
            value={target}
            editable={!busy}
            placeholder={
              provider === "tailscale" ? "computer.example.ts.net:9443" : "10.0.0.1:3783"
            }
            autoCorrect={false}
            autoCapitalize="none"
            onChangeText={setTarget}
          />
          {!backup ? (
            <>
              <ConnectionFormField
                label={gt`Pairing port override (optional)`}
                value={alias}
                keyboardType="number-pad"
                onChangeText={setAlias}
              />
              <AppText>{gt`For overlapping addresses, use a different port here and in the T3 pairing address. Keep the real server port above.`}</AppText>
            </>
          ) : null}
          {provider === "wireguard" ? (
            <>
              <Button
                tone="secondary"
                label={gt`Import WireGuard .conf`}
                disabled={busy}
                onPress={() => void pickFile()}
              />
              {file ? (
                <>
                  <AppText>{file.name}</AppText>
                  <Button
                    tone="text"
                    label={gt`Remove file`}
                    disabled={busy}
                    onPress={() => {
                      setFile(null);
                      setFileError(false);
                      setFailed(false);
                    }}
                  />
                </>
              ) : null}
              {fileError ? <AppText>{gt`Choose a .conf file up to 16 KB.`}</AppText> : null}
            </>
          ) : null}
          {!file ? (
            <>
              <ConnectionFormField
                label={
                  provider === "tailscale"
                    ? gt`Tailscale auth key (leave blank for browser sign-in)`
                    : gt`WireGuard peer JSON`
                }
                secureTextEntry
                autoComplete="off"
                autoCorrect={false}
                autoCapitalize="none"
                value={profile}
                editable={!busy}
                onChangeText={setProfile}
              />
              {provider === "wireguard" ? (
                <AppText selectable>
                  {JSON.stringify({
                    Address: "10.0.0.2",
                    PrivateKey: "…",
                    PublicKey: "…",
                    Endpoint: "192.0.2.1:51820",
                  })}
                </AppText>
              ) : null}
            </>
          ) : null}
        </>
      ) : null}
      {open ? (
        <Button
          label={
            busy
              ? gt`Connecting…`
              : provider === "tailscale" && !profile.trim()
                ? gt`Sign in with Tailscale`
                : gt`Connect`
          }
          disabled={
            busy || !target.trim() || (provider === "wireguard" && !file && !profile.trim())
          }
          onPress={() => void toggle()}
        />
      ) : null}
      {failed ? (
        <AppText>{gt`Could not open the private route. Check credentials and port. For a duplicate address, choose another pairing port or add a backup.`}</AppText>
      ) : null}
    </View>
  );
}
