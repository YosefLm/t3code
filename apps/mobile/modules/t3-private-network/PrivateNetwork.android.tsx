import { requireOptionalNativeModule } from "expo";
import { useGT } from "gt-react-native";
import { useState } from "react";
import { Platform, View } from "react-native";
import { AppText } from "../../src/components/ui/AppText";
import { Button } from "../../src/components/ui/Button";
import { ConnectionFormField } from "../../src/features/connection/ConnectionFormField";

const providers = { tailscale: "Tailscale", wireguard: "WireGuard" };
type Provider = keyof typeof providers;
type Tunnel = {
  status(): string;
  connect(provider: Provider, target: string, profile: string): Promise<void>;
  disconnect(): Promise<void>;
};

export function PrivateNetwork() {
  const tunnel =
    Platform.OS === "android" ? requireOptionalNativeModule<Tunnel>("T3PrivateNetwork") : null;
  return tunnel ? <Controls tunnel={tunnel} /> : null;
}

function Controls({ tunnel }: { readonly tunnel: Tunnel }) {
  const gt = useGT();
  const [active, setActive] = useState(() => tunnel.status());
  const [open, setOpen] = useState(false);
  const [provider, setProvider] = useState<Provider>("tailscale");
  const [target, setTarget] = useState("");
  const [profile, setProfile] = useState("");
  const [busy, setBusy] = useState(false);
  const [failed, setFailed] = useState(false);

  async function toggle() {
    setBusy(true);
    setFailed(false);
    try {
      if (active) await tunnel.disconnect();
      else await tunnel.connect(provider, target.trim(), profile.trim());
      setOpen(false);
    } catch {
      setFailed(true);
    } finally {
      setActive(tunnel.status());
      setProfile("");
      setBusy(false);
    }
  }

  return (
    <View className="gap-3">
      <Button
        tone="secondary"
        label={active || gt`Private network`}
        disabled={busy}
        onPress={() => {
          setOpen(!open);
          setProfile("");
          setFailed(false);
          setActive(tunnel.status());
        }}
      />
      {open && !active ? (
        <>
          <View className="flex-row gap-2">
            {Object.entries(providers).map(([id, name]) => (
              <Button
                key={id}
                label={name}
                disabled={busy}
                tone={provider === id ? "primary" : "secondary"}
                onPress={() => {
                  setProvider(id as Provider);
                  setProfile("");
                  setTarget("");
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
      {open ? (
        <Button
          label={busy ? gt`Connecting…` : active ? gt`Disconnect` : gt`Connect`}
          disabled={
            busy || (!active && (!target.trim() || (provider === "wireguard" && !profile.trim())))
          }
          onPress={() => void toggle()}
        />
      ) : null}
      {failed ? (
        <AppText>{gt`Could not open the private route. Check your credentials, host and port.`}</AppText>
      ) : null}
    </View>
  );
}
