package com.wechattodo.assistant;

import android.content.Context;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import com.k2fsa.sherpa.onnx.*;
import java.util.Arrays;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/** Foreground Mandarin dictation. Audio stays in memory and is discarded after decoding. */
final class LocalDictation {
    private static final int RATE=16000;
    private static final String DIR="dictation/";

    private static OnlineRecognizer open(Context context){
        OnlineRecognizerConfig config=new OnlineRecognizerConfig();
        config.setDecodingMethod("modified_beam_search");
        OnlineModelConfig model=config.getModelConfig();
        model.setModelType("zipformer");
        model.setNumThreads(2);
        model.setTokens(DIR+"tokens.txt");
        model.getTransducer().setEncoder(DIR+"encoder.onnx");
        model.getTransducer().setDecoder(DIR+"decoder.onnx");
        model.getTransducer().setJoiner(DIR+"joiner.onnx");
        config.setEnableEndpoint(false);
        return new OnlineRecognizer(context.getAssets(),config);
    }

    interface Source { int read(float[] samples); }

    static synchronized String listen(Context context,BooleanSupplier stop,BooleanSupplier cancelled,
                                      Consumer<String> preview){
        if(stop.getAsBoolean())return "";
        if(context.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)
                !=android.content.pm.PackageManager.PERMISSION_GRANTED)throw new SecurityException();
        AudioFormat format=new AudioFormat.Builder().setSampleRate(RATE)
                .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
                .setEncoding(AudioFormat.ENCODING_PCM_FLOAT).build();
        AudioRecord mic=new AudioRecord.Builder().setAudioSource(MediaRecorder.AudioSource.VOICE_RECOGNITION)
                .setAudioFormat(format).setBufferSizeInBytes(RATE*4*4).build();
        // Capture independently of model loading and decoding. On release the microphone
        // closes immediately and the decoder drains only audio already captured.
        ArrayBlockingQueue<float[]> audio=new ArrayBlockingQueue<>(500);
        AtomicReference<RuntimeException> failure=new AtomicReference<>();
        Thread capture=new Thread(()->{
            try{
                if(stop.getAsBoolean())return;
                mic.startRecording();
                if(mic.getRecordingState()!=AudioRecord.RECORDSTATE_RECORDING)throw new IllegalStateException();
                preview.accept("正在听，上滑取消");
                while(!stop.getAsBoolean()&&!Thread.currentThread().isInterrupted()){
                    float[] block=new float[RATE/50];
                    int n=mic.read(block,0,block.length,AudioRecord.READ_BLOCKING);
                    if(n<0)throw new IllegalStateException("Audio read failed");
                    if(n>0&&!audio.offer(n==block.length?block:Arrays.copyOf(block,n)))
                        throw new IllegalStateException("Decoder too slow");
                }
            }catch(RuntimeException e){failure.set(e);}
            finally{mic.release();}
        },"dictation-mic");
        capture.start();
        try{
            return decode(context,buffer->{
                while(!cancelled.getAsBoolean()){
                    boolean ended=!capture.isAlive();
                    float[] block;
                    try{block=audio.poll(25,java.util.concurrent.TimeUnit.MILLISECONDS);}
                    catch(InterruptedException e){Thread.currentThread().interrupt();return 0;}
                    if(failure.get()!=null)throw failure.get();
                    if(block!=null){
                        System.arraycopy(block,0,buffer,0,block.length);
                        return block.length;
                    }
                    if(ended)break;
                }
                return 0;
            },cancelled,preview);
        }finally{
            capture.interrupt();
        }
    }

    static String decode(Context context,Source source,BooleanSupplier cancelled,
                         Consumer<String> preview){
        OnlineRecognizer recognizer=open(context);
        try{
            OnlineStream stream=recognizer.createStream("");
            try{
                float[] samples=new float[RATE/50];
                String previous="";
                while(!cancelled.getAsBoolean()){
                    int count=source.read(samples);
                    if(count<0)throw new IllegalStateException("Audio read failed");
                    if(count==0)break;
                    stream.acceptWaveform(count==samples.length?samples:Arrays.copyOf(samples,count),RATE);
                    while(recognizer.isReady(stream))recognizer.decode(stream);
                    String text=recognizer.getResult(stream).getText().strip();
                    if(!text.isEmpty()&&!text.equals(previous))preview.accept(text);
                    previous=text;
                }
                if(cancelled.getAsBoolean())return "";
                // Flush the final syllables when the user stops immediately after speaking.
                stream.acceptWaveform(new float[RATE],RATE);
                stream.inputFinished();
                while(recognizer.isReady(stream))recognizer.decode(stream);
                return recognizer.getResult(stream).getText().strip();
            }finally{stream.release();}
        }finally{recognizer.release();}
    }
}
