package com.example.carrerainteligente;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.AlertDialog;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothSocket;
import android.content.Context;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.text.InputType;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;

import com.google.firebase.database.DataSnapshot;
import com.google.firebase.database.DatabaseError;
import com.google.firebase.database.DatabaseReference;
import com.google.firebase.database.FirebaseDatabase;
import com.google.firebase.database.ValueEventListener;

import java.io.IOException;
import java.io.OutputStream;
import java.util.UUID;

public class MainActivity extends AppCompatActivity implements SensorEventListener {

    // Interfaces Visuales Básicas
    private TextView tvEstado, tvEstadoDetalle, tvVelocidad, tvDireccion, tvFirebase, tvEsp32, tvModelo, imgCarroAnimado, tvSensorActivo;
    private ProgressBar pbVelocidad;
    private Button btnReversa, btnLuces, btnCandado;

    // INTERFACES PARA CONTROL DUAL
    private TextView tvWifiSsid, tvPing, tvEstadoBT;
    private Button btnResetWifi, btnConectarBT, btnSelectorModo, btnTerminalWifi;

    // Hardware Nativo
    private SensorManager sensorManager;
    private Sensor aceleradorLineal, sensorGravedad, sensorLuz, sensorProximidad;
    private LocationManager locationManager;

    // Enlaces de Red
    private DatabaseReference myRef;
    private DatabaseReference pingRef;

    // Bluetooth Sockets
    private BluetoothAdapter btAdapter;
    private BluetoothSocket btSocket;
    private OutputStream btOutputStream;
    private final UUID UUID_SPP = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB");
    private boolean isBluetoothConectado = false;
    private boolean claveBtVerificada = false;
    private boolean usarControlBluetooth = false;
    private String ultimoComandoBTMandado = "";

    // Lógica del Carro Intacta
    private int velocidadActual = 0;
    private String estadoActual = "PARKING";
    private String direccionActual = "CENTRO";
    private String sentidoActual = "ADELANTE";
    private String estadoLuces = "OFF";
    private String coordsGps = "Buscando satélites...";

    private boolean isReversaActivada = false;
    private boolean candadoEmergencia = false;
    private boolean turboArmado = false;
    private boolean enModoTurbo = false;
    private int estadoLucesBoton = 0;
    private boolean estadoFreno = true;
    private String estadoDireccional = "off";

    // Variables de control interno para el cambio de red
    private boolean isEsp32Online = false;
    private String lastKnownSsid = "DESCONOCIDO";
    private String lastKnownPing = "-- ms";
    private int lastKnownPingColor = Color.WHITE;
    private boolean isInGpsZone = false;

    // Filtros Anti-Lag Estables
    private int ultimaVelocidadEnviada = -1;
    private String ultimaDireccionEnviada = "";
    private String ultimoSentidoEnviado = "";
    private String ultimasLucesEnviadas = "";
    private String ultimoEstadoEnviado = "";
    private boolean ultimoFrenoEnviado = false;
    private String ultimaDireccionalEnviada = "";

    // Calibración Original CUBOT (Aquí estaba el error)
    private boolean esCubot;
    private double multiplicadorSensibilidad = 1.9;
    private double aceleracionSuavizada = 0.0;
    private float rotacionActualAnimacion = 0f;

    // Controladores
    private Handler stopHandler = new Handler();
    private Handler turboHandler = new Handler();
    private Handler pingHandler = new Handler();
    private Handler btStreamHandler = new Handler();
    private Runnable stopRunnable;

    // Hilo constante para evitar el timeout de 2.5 segundos en el ESP32 al estar estático
    private Runnable btStreamRunnable = new Runnable() {
        @Override
        public void run() {
            if (usarControlBluetooth && isBluetoothConectado && claveBtVerificada) {
                String cmdFreno = estadoFreno ? "1" : "0";
                String paqueteBT = "BT:" + velocidadActual + "," + direccionActual.toLowerCase() + "," +
                        sentidoActual.toLowerCase() + "," + estadoLuces + "," + cmdFreno + "\n";
                enviarComandoBT(paqueteBT);
            }
            btStreamHandler.postDelayed(this, 300); // Envía un paquete cada 300ms
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (getSupportActionBar() != null) getSupportActionBar().hide();
        getWindow().setFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN, WindowManager.LayoutParams.FLAG_FULLSCREEN);
        setContentView(R.layout.activity_main);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ActivityCompat.requestPermissions(this, new String[]{
                    Manifest.permission.BLUETOOTH_CONNECT,
                    Manifest.permission.BLUETOOTH_SCAN,
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION
            }, 100);
        }

        // Vinculación UI Completa
        tvEstado = findViewById(R.id.tvEstado);
        tvEstadoDetalle = findViewById(R.id.tvEstadoDetalle);
        tvVelocidad = findViewById(R.id.tvVelocidad);
        tvDireccion = findViewById(R.id.tvDireccion);
        tvFirebase = findViewById(R.id.tvFirebase);
        tvEsp32 = findViewById(R.id.tvEsp32);
        imgCarroAnimado = findViewById(R.id.imgCarroAnimado);
        pbVelocidad = findViewById(R.id.pbVelocidad);
        btnReversa = findViewById(R.id.btnReversa);
        btnLuces = findViewById(R.id.btnLuces);
        btnCandado = findViewById(R.id.btnCandado);
        tvSensorActivo = findViewById(R.id.tvSensorActivo);
        tvModelo = findViewById(R.id.tvModelo);

        tvWifiSsid = findViewById(R.id.tvWifiSsid);
        tvPing = findViewById(R.id.tvPing);
        tvEstadoBT = findViewById(R.id.tvEstadoBT);
        btnResetWifi = findViewById(R.id.btnResetWifi);
        btnConectarBT = findViewById(R.id.btnConectarBT);
        btnSelectorModo = findViewById(R.id.btnSelectorModo);
        btnTerminalWifi = findViewById(R.id.btnTerminalWifi);

        btAdapter = BluetoothAdapter.getDefaultAdapter();
        myRef = FirebaseDatabase.getInstance().getReference("carro");
        pingRef = FirebaseDatabase.getInstance().getReference("carro/ping");

        String fabricante = Build.MANUFACTURER;
        esCubot = fabricante.equalsIgnoreCase("CUBOT");
        if (esCubot) {
            tvModelo.setText("SYS: CUBOT V9.0 (GPS RÚBRICA)");
            multiplicadorSensibilidad = 1.9;
        } else {
            tvModelo.setText("SYS: ESTÁNDAR V9.0");
            multiplicadorSensibilidad = 1.0;
        }

        iniciarServiciosWeb();
        iniciarBotonesDuales();
        actualizarBloqueosUI();

        sensorManager = (SensorManager) getSystemService(SENSOR_SERVICE);
        if (sensorManager != null) {
            aceleradorLineal = sensorManager.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION);
            sensorGravedad = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
            sensorLuz = sensorManager.getDefaultSensor(Sensor.TYPE_LIGHT);
            sensorProximidad = sensorManager.getDefaultSensor(Sensor.TYPE_PROXIMITY);
        }

        locationManager = (LocationManager) getSystemService(Context.LOCATION_SERVICE);
        iniciarGPS();

        stopRunnable = () -> {
            if (!candadoEmergencia && !enModoTurbo) {
                velocidadActual = 0;
                estadoActual = "PARKING";
                aceleracionSuavizada = 0;
                actualizarInterfazYFirebase();
            }
        };
    }

    private void iniciarServiciosWeb() {
        myRef.child("esp32_status").setValue("OFFLINE");
        tvFirebase.setText("ONLINE ✓");
        tvFirebase.setTextColor(Color.parseColor("#00E676"));

        myRef.child("esp32_status").addValueEventListener(new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                String estadoMotor = snapshot.getValue(String.class);
                if ("ONLINE".equals(estadoMotor)) {
                    isEsp32Online = true;
                    tvEsp32.setText("EN LÍNEA ✓"); tvEsp32.setTextColor(Color.parseColor("#00E676"));
                    if (!usarControlBluetooth && !lastKnownSsid.equals("DESCONOCIDO")) {
                        tvWifiSsid.setText(lastKnownSsid);
                        tvWifiSsid.setTextColor(Color.parseColor("#00E5FF"));
                    }
                } else {
                    isEsp32Online = false;
                    tvEsp32.setText("PERDIDO ⚠"); tvEsp32.setTextColor(Color.parseColor("#FF5252"));
                    if (!usarControlBluetooth) {
                        tvWifiSsid.setText("DESCONOCIDO");
                        tvWifiSsid.setTextColor(Color.parseColor("#FF5252"));
                    }
                }
            }
            @Override public void onCancelled(@NonNull DatabaseError error) {}
        });

        myRef.child("wifi_ssid").addValueEventListener(new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                String ssid = snapshot.getValue(String.class);
                if (ssid != null && !ssid.isEmpty() && !ssid.equals("DESCONECTADO")) {
                    lastKnownSsid = ssid;
                } else {
                    lastKnownSsid = "DESCONOCIDO";
                }

                if (!usarControlBluetooth) {
                    if (isEsp32Online && !lastKnownSsid.equals("DESCONOCIDO")) {
                        tvWifiSsid.setText(lastKnownSsid); tvWifiSsid.setTextColor(Color.parseColor("#00E5FF"));
                    } else {
                        tvWifiSsid.setText("DESCONOCIDO"); tvWifiSsid.setTextColor(Color.parseColor("#FF5252"));
                    }
                }
            }
            @Override public void onCancelled(@NonNull DatabaseError error) {}
        });

        pingHandler.postDelayed(new Runnable() {
            @Override
            public void run() {
                if (!usarControlBluetooth) pingRef.setValue(System.currentTimeMillis());
                pingHandler.postDelayed(this, 1000);
            }
        }, 1000);

        pingRef.addValueEventListener(new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                Long tiempoEnviado = snapshot.getValue(Long.class);
                if (tiempoEnviado != null) {
                    long lagMs = System.currentTimeMillis() - tiempoEnviado;
                    lastKnownPing = lagMs + " ms";
                    if (lagMs < 150) lastKnownPingColor = Color.parseColor("#00E676");
                    else if (lagMs < 400) lastKnownPingColor = Color.parseColor("#FFC107");
                    else lastKnownPingColor = Color.parseColor("#FF5252");

                    if (!usarControlBluetooth) {
                        tvPing.setText(lastKnownPing);
                        tvPing.setTextColor(lastKnownPingColor);
                    }
                }
            }
            @Override public void onCancelled(@NonNull DatabaseError error) {}
        });
    }

    private void actualizarBloqueosUI() {
        if (usarControlBluetooth) {
            btnResetWifi.setEnabled(false);
            btnResetWifi.setBackgroundColor(Color.parseColor("#424242"));
            btnTerminalWifi.setEnabled(true);
            btnTerminalWifi.setBackgroundColor(Color.parseColor("#00B0FF"));

            tvWifiSsid.setText("OCULTO"); tvWifiSsid.setTextColor(Color.GRAY);
            tvPing.setText("-- ms"); tvPing.setTextColor(Color.GRAY);
            tvEstadoBT.setText("EN USO"); tvEstadoBT.setTextColor(Color.parseColor("#00E676"));
        } else {
            btnTerminalWifi.setEnabled(false);
            btnTerminalWifi.setBackgroundColor(Color.parseColor("#424242"));
            btnResetWifi.setEnabled(true);
            btnResetWifi.setBackgroundColor(Color.parseColor("#D50000"));

            if (isBluetoothConectado && claveBtVerificada) {
                tvEstadoBT.setText("INACTIVO"); tvEstadoBT.setTextColor(Color.parseColor("#FFC107"));
            } else {
                tvEstadoBT.setText("DESCONECTADO"); tvEstadoBT.setTextColor(Color.parseColor("#FF5252"));
            }

            // RESTAURACIÓN INMEDIATA DE LA RED Y EL PING LIVE
            if (isEsp32Online && !lastKnownSsid.equals("DESCONOCIDO")) {
                tvWifiSsid.setText(lastKnownSsid);
                tvWifiSsid.setTextColor(Color.parseColor("#00E5FF"));
            } else {
                tvWifiSsid.setText("DESCONOCIDO");
                tvWifiSsid.setTextColor(Color.parseColor("#FF5252"));
            }
            tvPing.setText(lastKnownPing);
            tvPing.setTextColor(lastKnownPingColor);
        }
    }

    private void iniciarBotonesDuales() {
        btnConectarBT.setOnClickListener(v -> {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                if (ActivityCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED ||
                        ActivityCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
                    Toast.makeText(this, "Acepta los permisos de Ubicación y Bluetooth en pantalla.", Toast.LENGTH_LONG).show();
                    ActivityCompat.requestPermissions(this, new String[]{
                            Manifest.permission.BLUETOOTH_CONNECT,
                            Manifest.permission.BLUETOOTH_SCAN,
                            Manifest.permission.ACCESS_FINE_LOCATION,
                            Manifest.permission.ACCESS_COARSE_LOCATION
                    }, 100);
                    return;
                }
            }

            if (btAdapter == null || !btAdapter.isEnabled()) {
                Toast.makeText(this, "Enciende el Bluetooth de tu teléfono primero", Toast.LENGTH_SHORT).show();
                return;
            }

            if (!isBluetoothConectado) conectarAlESP32();
        });

        btnSelectorModo.setOnClickListener(v -> {
            if (usarControlBluetooth) {
                usarControlBluetooth = false;
                btnSelectorModo.setText("MODO: WIFI");
                btnSelectorModo.setBackgroundColor(Color.parseColor("#2962FF"));
                Toast.makeText(this, "Controlando por Internet (Firebase)", Toast.LENGTH_SHORT).show();
            } else {
                if (isBluetoothConectado && claveBtVerificada) {
                    usarControlBluetooth = true;
                    btnSelectorModo.setText("MODO: BLUETOOTH");
                    btnSelectorModo.setBackgroundColor(Color.parseColor("#009688"));
                    Toast.makeText(this, "Controlando por Bluetooth Directo", Toast.LENGTH_SHORT).show();
                } else {
                    Toast.makeText(this, "Debes vincular y poner la clave BT primero", Toast.LENGTH_SHORT).show();
                }
            }
            actualizarBloqueosUI();
        });

        btnTerminalWifi.setOnClickListener(v -> dialogoTerminalInyectarRed());

        btnResetWifi.setOnClickListener(v -> {
            myRef.child("reset_wifi").setValue(true);
            Toast.makeText(this, "Orden de Amnesia Wi-Fi enviada...", Toast.LENGTH_SHORT).show();
        });

        imgCarroAnimado.setOnClickListener(v -> {
            if (candadoEmergencia) return;
            turboArmado = !turboArmado;
            if (turboArmado) {
                imgCarroAnimado.setShadowLayer(50, 0, 0, Color.parseColor("#FFEA00"));
                imgCarroAnimado.setText("🔆🚘🔆");
            } else {
                imgCarroAnimado.setShadowLayer(50, 0, 0, Color.parseColor("#00E5FF"));
                imgCarroAnimado.setText("🚘");
            }
            actualizarInterfazYFirebase();
        });

        btnReversa.setOnClickListener(v -> {
            if (candadoEmergencia) return;
            isReversaActivada = !isReversaActivada;
            if (isReversaActivada) {
                sentidoActual = "REVERSA";
                btnReversa.setBackgroundColor(Color.parseColor("#FFC107"));
                btnReversa.setText("MODO: REVERSA");
            } else {
                sentidoActual = "ADELANTE";
                btnReversa.setBackgroundColor(Color.parseColor("#5C6BC0"));
                btnReversa.setText("MODO: DRIVE");
            }
            actualizarInterfazYFirebase();
        });

        btnLuces.setOnClickListener(v -> {
            estadoLucesBoton++;
            if (estadoLucesBoton > 2) estadoLucesBoton = 0;
            if (estadoLucesBoton == 0) {
                btnLuces.setText("LUCES: AUTO"); btnLuces.setBackgroundColor(Color.parseColor("#5C6BC0"));
            } else if (estadoLucesBoton == 1) {
                btnLuces.setText("LUCES: ON"); btnLuces.setBackgroundColor(Color.parseColor("#FFC107"));
                estadoLuces = "ON";
                actualizarInterfazYFirebase();
            } else {
                btnLuces.setText("LUCES: OFF"); btnLuces.setBackgroundColor(Color.parseColor("#424242"));
                estadoLuces = "OFF";
                actualizarInterfazYFirebase();
            }
        });

        btnCandado.setOnClickListener(v -> {
            candadoEmergencia = !candadoEmergencia;
            if (candadoEmergencia) {
                btnCandado.setBackgroundColor(Color.parseColor("#D50000"));
                btnCandado.setText("CANDADO: ACTIVADO");
                velocidadActual = 0; estadoActual = "BLOQUEADO"; direccionActual = "CENTRO"; estadoFreno = true;
                enModoTurbo = false; turboArmado = false;
                imgCarroAnimado.setShadowLayer(50, 0, 0, Color.parseColor("#00E5FF"));
                imgCarroAnimado.setText("🚘");
                actualizarInterfazYFirebase();
            } else {
                btnCandado.setBackgroundColor(Color.parseColor("#5C6BC0"));
                btnCandado.setText("CANDADO: LIBRE");
                estadoActual = "PARKING";
                actualizarInterfazYFirebase();
            }
        });
    }

    private void conectarAlESP32() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                (ActivityCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED)) {
            return;
        }

        tvEstadoBT.setText("BUSCANDO..."); tvEstadoBT.setTextColor(Color.YELLOW);
        new Thread(() -> {
            boolean encontrado = false;
            @SuppressLint("MissingPermission")
            java.util.Set<BluetoothDevice> pairedDevices = btAdapter.getBondedDevices();

            for (BluetoothDevice device : pairedDevices) {
                @SuppressLint("MissingPermission") String deviceName = device.getName();

                if (deviceName.equals("CarreraInteligente_BT")) {
                    encontrado = true;
                    try {
                        @SuppressLint("MissingPermission")
                        BluetoothSocket tempSocket = device.createRfcommSocketToServiceRecord(UUID_SPP);
                        btSocket = tempSocket;

                        btSocket.connect();
                        btOutputStream = btSocket.getOutputStream();
                        isBluetoothConectado = true;
                        runOnUiThread(() -> {
                            tvEstadoBT.setText("BLOQUEADO"); tvEstadoBT.setTextColor(Color.parseColor("#FFC107"));
                            dialogoClaveMilitar();
                        });
                    } catch (IOException e) {
                        runOnUiThread(() -> { tvEstadoBT.setText("FALLÓ"); tvEstadoBT.setTextColor(Color.RED); });
                    }
                    break;
                }
            }
            if (!encontrado) {
                runOnUiThread(() -> {
                    tvEstadoBT.setText("NO VINCULADO"); tvEstadoBT.setTextColor(Color.RED);
                    Toast.makeText(MainActivity.this, "Ve a Ajustes y vincula CarreraInteligente_BT", Toast.LENGTH_LONG).show();
                });
            }
        }).start();
    }

    private void dialogoClaveMilitar() {
        AlertDialog.Builder builder = new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert);
        builder.setTitle("🔐 Candado Bluetooth");
        builder.setMessage("Ingresa la clave secreta de vinculación:");
        final EditText input = new EditText(this);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        input.setTextColor(Color.WHITE); builder.setView(input);

        builder.setPositiveButton("DESBLOQUEAR", (dialog, which) -> {
            String clave = input.getText().toString().trim();
            if (clave.equals("MEcx291#$")) {
                claveBtVerificada = true;
                btnConectarBT.setBackgroundColor(Color.GRAY); btnConectarBT.setText("BT DESBLOQUEADO");
                enviarComandoBT(clave + "\n");
                actualizarBloqueosUI();
                Toast.makeText(this, "ACCESO CONCEDIDO.", Toast.LENGTH_SHORT).show();
            } else {
                Toast.makeText(this, "CLAVE INCORRECTA.", Toast.LENGTH_LONG).show();
                try { btSocket.close(); isBluetoothConectado = false; tvEstadoBT.setText("DESCONECTADO"); } catch (Exception e){}
            }
        });
        builder.setCancelable(false); builder.show();
    }

    private void dialogoTerminalInyectarRed() {
        AlertDialog.Builder builder = new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert);
        builder.setTitle("📡 Inyectar Red Wi-Fi");
        LinearLayout layout = new LinearLayout(this); layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(40, 20, 40, 20);
        final EditText etSsid = new EditText(this); etSsid.setHint("SSID de Red"); etSsid.setTextColor(Color.WHITE); layout.addView(etSsid);
        final EditText etPass = new EditText(this); etPass.setHint("Contraseña"); etPass.setTextColor(Color.WHITE); layout.addView(etPass);

        builder.setView(layout);
        builder.setPositiveButton("MANDAR", (dialog, which) -> {
            String comando = etSsid.getText().toString().trim() + "," + etPass.getText().toString().trim() + "\n";
            enviarComandoBT(comando);
            Toast.makeText(this, "Enviado. El ESP32 se reiniciará.", Toast.LENGTH_LONG).show();
        });
        builder.setNegativeButton("Cancelar", (dialog, which) -> dialog.cancel()); builder.show();
    }

    private void enviarComandoBT(String cmd) {
        if (btOutputStream != null) {
            try { btOutputStream.write(cmd.getBytes()); } catch (IOException e) { e.printStackTrace(); }
        }
    }

    @SuppressLint("MissingPermission")
    private void iniciarGPS() {
        if (ActivityCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) return;
        LocationListener locationListener = new LocationListener() {
            @Override
            public void onLocationChanged(@NonNull Location location) {
                double lat = location.getLatitude(); double lng = location.getLongitude();
                coordsGps = "Lat: " + lat + ", Lng: " + lng;
                if (!usarControlBluetooth) myRef.child("gps_telemetria").setValue(coordsGps);

                if (Math.abs(lat - 19.2330) < 0.002 && Math.abs(lng - (-98.2388)) < 0.002) {
                    isInGpsZone = true;
                    findViewById(R.id.layoutPrincipal).setBackgroundColor(Color.parseColor("#1B5E20"));
                } else {
                    isInGpsZone = false;
                    findViewById(R.id.layoutPrincipal).setBackgroundColor(Color.parseColor("#0A0B10"));
                }
                actualizarInterfazYFirebase();
            }
        };
        locationManager.requestLocationUpdates(LocationManager.GPS_PROVIDER, 3000, 2, locationListener);
    }

    @Override
    public void onSensorChanged(SensorEvent event) {
        if (candadoEmergencia) return;

        if (event.sensor.getType() == Sensor.TYPE_PROXIMITY && turboArmado) {
            if (event.values[0] < 3.0 && !enModoTurbo) {
                enModoTurbo = true; velocidadActual = 100; estadoActual = "HYPER-DRIVE"; sentidoActual = "ADELANTE";
                isReversaActivada = false;
                btnReversa.setBackgroundColor(Color.parseColor("#5C6BC0")); btnReversa.setText("MODO: DRIVE");

                actualizarInterfazYFirebase();

                turboHandler.postDelayed(() -> {
                    enModoTurbo = false;
                    if (!candadoEmergencia) {
                        velocidadActual = 0; estadoActual = "PARKING"; aceleracionSuavizada = 0;
                        actualizarInterfazYFirebase();
                    }
                }, 3000);
            }
        }
        if (enModoTurbo) return;

        if (event.sensor.getType() == Sensor.TYPE_LIGHT) {
            if (estadoLucesBoton == 0) {
                float nivelLuz = event.values[0];
                String nuevoEstado = (nivelLuz < 15.0) ? "ON" : "OFF";
                if (!nuevoEstado.equals(estadoLuces)) {
                    estadoLuces = nuevoEstado;
                    actualizarInterfazYFirebase();
                }
            }
        }

        if (event.sensor.getType() == Sensor.TYPE_LINEAR_ACCELERATION) {
            float empujeFrontal = event.values[2];
            double magnitudCruda = Math.abs(empujeFrontal);

            aceleracionSuavizada = aceleracionSuavizada + 0.15 * (magnitudCruda - aceleracionSuavizada);
            if (aceleracionSuavizada < 1.5) { aceleracionSuavizada = 0; }
            double magnitud = aceleracionSuavizada / multiplicadorSensibilidad;

            if (magnitud >= 2.0) {
                //stopHandler.removeCallbacks(stopRunnable);
                //stopHandler.postDelayed(stopRunnable, 2000);

                int velocidadCalculada = 0; String estadoCalculado = "";
                if (magnitud >= 2.0 && magnitud < 4.0) { velocidadCalculada = 30; estadoCalculado = "CRUCERO"; }
                else if (magnitud >= 4.0 && magnitud < 6.0) { velocidadCalculada = 60; estadoCalculado = "AVANCE MEDIO"; }
                else if (magnitud >= 6.0 && magnitud < 8.0) { velocidadCalculada = 80; estadoCalculado = "PERSECUSIÓN"; }
                else if (magnitud >= 8.0) { velocidadCalculada = 100; estadoCalculado = "HYPER-DRIVE"; }

                if (velocidadCalculada > velocidadActual) {
                    velocidadActual = velocidadCalculada; estadoActual = estadoCalculado;
                    actualizarInterfazYFirebase();
                }
            }
        }

        if (event.sensor.getType() == Sensor.TYPE_ACCELEROMETER) {
            float inclinacionY = event.values[1];

            if (Math.abs(inclinacionY) < 2.0) { inclinacionY = 0; }
            if (Math.abs(inclinacionY) >= 2.5) {
                //stopHandler.removeCallbacks(stopRunnable);
                //stopHandler.postDelayed(stopRunnable, 2000);
            }

            float gradosObjetivo = inclinacionY * 5;
            rotacionActualAnimacion = rotacionActualAnimacion + 0.15f * (gradosObjetivo - rotacionActualAnimacion);
            imgCarroAnimado.setRotation(rotacionActualAnimacion);

            String nuevaDireccion = "CENTRO";
            if (inclinacionY > 3.0) { nuevaDireccion = "DERECHA"; }
            else if (inclinacionY < -3.0) { nuevaDireccion = "IZQUIERDA"; }

            if (!nuevaDireccion.equals(direccionActual)) {
                direccionActual = nuevaDireccion;
                actualizarInterfazYFirebase();
            }
        }
    }

    private void actualizarInterfazYFirebase() {
        if (candadoEmergencia) {
            tvSensorActivo.setText("BLOQUEADO"); tvSensorActivo.setTextColor(Color.parseColor("#FF5252"));
        } else if (enModoTurbo) {
            tvSensorActivo.setText("TURBO (PROX)"); tvSensorActivo.setTextColor(Color.parseColor("#FF1744"));
        } else if (velocidadActual > 0) {
            tvSensorActivo.setText("ACELERÓMETRO"); tvSensorActivo.setTextColor(Color.parseColor("#00E676"));
        } else {
            tvSensorActivo.setText("EN ESPERA"); tvSensorActivo.setTextColor(Color.parseColor("#00E676"));
        }

        tvVelocidad.setText(String.valueOf(velocidadActual));
        pbVelocidad.setProgress(velocidadActual);

        // TEXTO PRIORITARIO
        if (velocidadActual > 0 || enModoTurbo) {
            tvEstadoDetalle.setText(estadoActual);
            tvEstadoDetalle.setTextColor(Color.parseColor("#5C6BC0"));
        } else {
            if (isInGpsZone) {
                tvEstadoDetalle.setText("¡Bienvenido al punto clave!");
                tvEstadoDetalle.setTextColor(Color.WHITE);
            } else {
                tvEstadoDetalle.setText(estadoActual);
                tvEstadoDetalle.setTextColor(Color.parseColor("#5C6BC0"));
            }
        }

        tvDireccion.setText(direccionActual);

        if (candadoEmergencia) { tvEstado.setText("X"); tvEstado.setTextColor(Color.parseColor("#D50000")); }
        else if (sentidoActual.equals("REVERSA")) { tvEstado.setText("R"); tvEstado.setTextColor(Color.parseColor("#FFC107")); }
        else if (velocidadActual > 0) { tvEstado.setText("D"); tvEstado.setTextColor(Color.parseColor("#00E5FF")); }
        else { tvEstado.setText("P"); tvEstado.setTextColor(Color.parseColor("#5C6BC0")); }

        if (candadoEmergencia) {
            tvVelocidad.setTextColor(Color.parseColor("#424242"));
            pbVelocidad.setProgressTintList(ColorStateList.valueOf(Color.parseColor("#424242")));
        } else if (velocidadActual == 100) {
            tvVelocidad.setTextColor(Color.parseColor("#FF1744"));
            pbVelocidad.setProgressTintList(ColorStateList.valueOf(Color.parseColor("#FF1744")));
        } else if (velocidadActual > 0) {
            tvVelocidad.setTextColor(Color.parseColor("#00E5FF"));
            pbVelocidad.setProgressTintList(ColorStateList.valueOf(Color.parseColor("#00E5FF")));
        } else {
            tvVelocidad.setTextColor(Color.parseColor("#5C6BC0"));
            pbVelocidad.setProgressTintList(ColorStateList.valueOf(Color.parseColor("#5C6BC0")));
        }

        estadoFreno = (velocidadActual == 0);
        if (direccionActual.equals("IZQUIERDA")) estadoDireccional = "izquierda";
        else if (direccionActual.equals("DERECHA")) estadoDireccional = "derecha";
        else estadoDireccional = "off";

        // ENVÍO DE DATOS
        if (usarControlBluetooth && isBluetoothConectado && claveBtVerificada) {
            // No hacemos nada extra aquí porque el runnable btStreamRunnable lo está haciendo automáticamente
        }
        else {
            if (velocidadActual != ultimaVelocidadEnviada) { myRef.child("velocidad").setValue(velocidadActual); ultimaVelocidadEnviada = velocidadActual; }
            if (!direccionActual.equals(ultimaDireccionEnviada)) { myRef.child("direccion").setValue(direccionActual.toLowerCase()); ultimaDireccionEnviada = direccionActual; }
            if (!sentidoActual.equals(ultimoSentidoEnviado)) { myRef.child("sentido").setValue(sentidoActual.toLowerCase()); ultimoSentidoEnviado = sentidoActual; }
            if (!estadoActual.equals(ultimoEstadoEnviado)) { myRef.child("estado").setValue(estadoActual.toLowerCase()); ultimoEstadoEnviado = estadoActual; }
            if (!estadoLuces.equals(ultimasLucesEnviadas)) { myRef.child("luces").setValue(estadoLuces); ultimasLucesEnviadas = estadoLuces; }
            if (estadoFreno != ultimoFrenoEnviado) { myRef.child("freno").setValue(estadoFreno); ultimoFrenoEnviado = estadoFreno; }
            if (!estadoDireccional.equals(ultimaDireccionalEnviada)) { myRef.child("direccional").setValue(estadoDireccional); ultimaDireccionalEnviada = estadoDireccional; }
        }
    }

    @Override public void onAccuracyChanged(Sensor sensor, int accuracy) {}

    @Override protected void onResume() {
        super.onResume();
        if (aceleradorLineal != null) sensorManager.registerListener(this, aceleradorLineal, SensorManager.SENSOR_DELAY_GAME);
        if (sensorGravedad != null) sensorManager.registerListener(this, sensorGravedad, SensorManager.SENSOR_DELAY_GAME);
        if (sensorLuz != null) sensorManager.registerListener(this, sensorLuz, SensorManager.SENSOR_DELAY_UI);
        if (sensorProximidad != null) sensorManager.registerListener(this, sensorProximidad, SensorManager.SENSOR_DELAY_UI);
        btStreamHandler.postDelayed(btStreamRunnable, 300);
    }

    @Override protected void onPause() {
        super.onPause();
        sensorManager.unregisterListener(this);
        stopHandler.removeCallbacks(stopRunnable);
        turboHandler.removeCallbacksAndMessages(null);
        pingHandler.removeCallbacksAndMessages(null);
        btStreamHandler.removeCallbacksAndMessages(null);
    }
}