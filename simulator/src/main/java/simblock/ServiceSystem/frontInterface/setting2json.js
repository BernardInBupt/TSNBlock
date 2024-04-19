import fs from 'fs';

export function setting2Json() {
    let settingPath = "../../settings/SimulationConfiguration.java";



}
export function readJavaAsJson(path) {

    let json = JSON.stringify(json);

    return new Promise((resolve, reject) => {

        fs.open(path, 'w', (err, fd) => {
            if (err) reject(err);
            fs.appendFile(fd, json, 'utf8', (err) => {
                if (err) reject(err);
            });
            fs.close(fd, (err) => {
                if (err) reject(err);
                let hash = getFileHash(path)
                resolve(hash);
            });
        });

    })

}

export function saveJson(json, path) {

    json = JSON.stringify(json);

    return new Promise((resolve, reject) => {

        fs.open(path, 'w', (err, fd) => {
            if (err) reject(err);
            fs.appendFile(fd, json, 'utf8', (err) => {
                if (err) reject(err);
            });
            fs.close(fd, (err) => {
                if (err) reject(err);
                let hash = getFileHash(path)
                resolve(hash);
            });
        });

    })

}